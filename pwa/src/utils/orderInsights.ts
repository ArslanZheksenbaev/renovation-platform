import type { ContractStatus } from '@/types/contract.types';
import type { Milestone, Order } from '@/types/order.types';
import type { StagePayment } from '@/types/payment.types';
import { formatCountdown, formatPrice } from '@/utils/format';

export type Role = 'CUSTOMER' | 'BRIGADE' | 'ADMIN' | string | undefined;

export interface NextAction {
    text: string;
    tone: 'info' | 'warning' | 'danger' | 'success' | 'neutral';
    /** Куда ведёт кнопка действия */
    href: string;
    cta?: string;
}

export function sortedMilestones(order?: Pick<Order, 'milestones'> | null): Milestone[] {
    return [...(order?.milestones ?? [])].sort((a, b) => a.sortOrder - b.sortOrder);
}

export interface OrderProgress {
    accepted: number;
    total: number;
    paid: number;
    amount: number;
}

export function orderProgress(order: Pick<Order, 'milestones' | 'totalAmount'>, payments?: StagePayment[]): OrderProgress {
    const ms = order.milestones ?? [];
    return {
        accepted: ms.filter((m) => m.status === 'CONFIRMED').length,
        total: ms.length,
        paid: (payments ?? []).filter((p) => p.status === 'CONFIRMED').reduce((s, p) => s + p.amount, 0),
        amount: order.totalAmount,
    };
}

/** Что известно о заказе помимо его статуса: без этого подсказка отстаёт от реального шага */
export interface NextActionContext {
    /** Статус последнего договора; undefined — не загружен */
    contractStatus?: ContractStatus | null;
    /** Есть непросроченное предложение бригады по разбивке, ждущее решения заказчика */
    pendingProposal?: boolean;
}

const EXPIRY_WARN_MS = 2 * 24 * 60 * 60 * 1000;

/** «3 откликнулись бригады»: склонение для подсказки заказчику */
export function pluralBrigades(n: number): string {
    const m10 = n % 10;
    const m100 = n % 100;
    if (m10 === 1 && m100 !== 11) return `${n} бригада`;
    if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return `${n} бригады`;
    return `${n} бригад`;
}

const SIGNING: ContractStatus[] = ['PENDING_SIGN', 'CUSTOMER_SIGNED', 'BRIGADE_SIGNED'];

const label = (m: Milestone, ms: Milestone[]) => `Этап ${ms.indexOf(m) + 1} «${m.title}»`;

/**
 * Подсказка «что делать дальше» по заказу для конкретной роли.
 * order может быть без этапов (элемент списка) — тогда подсказка строится только по статусу.
 */
export function nextAction(
    order: Pick<Order, 'id' | 'status'> & { milestones?: Milestone[]; responsesCount?: number | null; publicationExpiresAt?: string | null },
    role: Role,
    payments: StagePayment[] = [],
    ctx: NextActionContext = {},
): NextAction | null {
    // Администратор смотрит заказ в режиме чтения: действий сторон ему не подсказываем
    if (role !== 'CUSTOMER' && role !== 'BRIGADE') return null;
    const base = `/orders/${order.id}`;
    const ms = sortedMilestones(order);
    const customer = role === 'CUSTOMER';

    switch (order.status) {
        case 'DRAFT':
            return customer
                ? { text: 'Черновик: назначьте бригаду, чтобы отправить ей заказ', tone: 'neutral', href: base, cta: 'Открыть' }
                : null;
        case 'PUBLISHED': {
            if (!customer) return null;
            const count = order.responsesCount ?? 0;
            const left = order.publicationExpiresAt ? new Date(order.publicationExpiresAt).getTime() - Date.now() : null;
            const expiring = left !== null && left > 0 && left <= EXPIRY_WARN_MS;
            const expiryText = expiring ? ` Публикация истекает через ${formatCountdown(order.publicationExpiresAt)}.` : '';
            if (count > 0) {
                return {
                    text: `${count % 10 === 1 && count % 100 !== 11 ? 'Откликнулась' : 'Откликнулись'} ${pluralBrigades(count)} — выберите исполнителя.${expiryText}`,
                    tone: 'warning', href: `${base}#responses`, cta: 'Выбрать',
                };
            }
            return {
                text: `Заказ опубликован — ждём откликов бригад.${expiryText}`,
                tone: expiring ? 'warning' : 'info', href: base, cta: 'Подробнее',
            };
        }
        case 'PENDING_BRIGADE':
            if (ctx.pendingProposal) {
                return customer
                    ? { text: 'Бригада предлагает другую разбивку оплаты — примите её или оставьте свою', tone: 'warning', href: base, cta: 'Рассмотреть' }
                    : { text: 'Ваша разбивка оплаты у заказчика на рассмотрении', tone: 'info', href: `${base}/accept`, cta: 'Открыть' };
            }
            return customer
                ? { text: 'Ждём подтверждения заказа от бригады', tone: 'info', href: base, cta: 'Подробнее' }
                : { text: 'Новый заказ: примите его, предложите свою разбивку или откажитесь', tone: 'warning', href: `${base}/accept`, cta: 'Рассмотреть' };
        case 'ACTIVE': {
            // Заказ остаётся ACTIVE и после подписания — дальше подсказываем по этапам
            const workStarted = ms.some((m) => m.status !== 'PENDING');
            if (ctx.contractStatus === 'FULLY_SIGNED' || (ctx.contractStatus === undefined && workStarted)) break;
            const contractHref = `${base}/contract`;
            if (ctx.contractStatus && SIGNING.includes(ctx.contractStatus)) {
                const iSigned = ctx.contractStatus === (customer ? 'CUSTOMER_SIGNED' : 'BRIGADE_SIGNED');
                return iSigned
                    ? { text: `Вы подписали договор — ждём подписи ${customer ? 'бригады' : 'заказчика'}`, tone: 'info', href: contractHref, cta: 'К договору' }
                    : { text: 'Договор согласован — подпишите его SMS-кодом', tone: 'warning', href: contractHref, cta: 'Подписать' };
            }
            if (ctx.contractStatus === 'READY_FOR_GENERATION') {
                return { text: 'Договор согласован — формируем PDF для подписи', tone: 'info', href: contractHref, cta: 'К договору' };
            }
            return { text: 'Следующий шаг — согласовать и подписать договор', tone: 'warning', href: contractHref, cta: 'К договору' };
        }
        case 'DISPUTED':
            return { text: 'Открыт спор — проверьте переписку и материалы', tone: 'danger', href: base, cta: 'Открыть заказ' };
        case 'COMPLETED':
            return { text: 'Заказ завершён — пакет документов доступен для скачивания', tone: 'success', href: base, cta: 'Документы' };
        case 'CANCELLED':
            return null;
        case 'IN_PROGRESS':
            break;
    }

    if (customer) {
        const submitted = ms.find((m) => m.status === 'SUBMITTED');
        if (submitted) {
            const left = formatCountdown(submitted.autoConfirmAt);
            return {
                text: `${label(submitted, ms)} ждёт проверки${left ? ` — автоприёмка через ${left}` : ''}`,
                tone: 'info',
                href: `${base}/milestones/${submitted.id}`,
                cta: 'Проверить',
            };
        }
        const due = payments.filter((p) => p.status === 'DUE');
        if (due.length) {
            return {
                text: `К оплате ${formatPrice(due.reduce((s, p) => s + p.amount, 0))} — переведите бригаде и нажмите «Оплатил»`,
                tone: 'warning',
                href: `${base}/milestones/${due[0].milestoneId}`,
                cta: 'Оплатить',
            };
        }
    } else {
        const marked = payments.find((p) => p.status === 'MARKED_PAID');
        if (marked) {
            return {
                text: `Заказчик отметил оплату ${formatPrice(marked.amount)} — подтвердите получение`,
                tone: 'warning',
                href: `${base}/milestones/${marked.milestoneId}`,
                cta: 'Подтвердить',
            };
        }
        const rework = ms.find((m) => m.status === 'REWORK');
        if (rework) {
            const left = formatCountdown(rework.reworkDueAt);
            return {
                text: `${label(rework, ms)} на доработке${left ? ` — осталось ${left}` : ''}`,
                tone: 'warning',
                href: `${base}/milestones/${rework.id}`,
                cta: 'Открыть',
            };
        }
    }

    const current = ms.find((m) => m.status === 'PENDING' || m.status === 'REWORK');
    if (current) {
        return customer
            ? { text: `Бригада выполняет ${label(current, ms).toLowerCase()}`, tone: 'neutral', href: base, cta: 'Открыть' }
            : { text: `Сдайте ${label(current, ms).toLowerCase()} с фотоотчётом`, tone: 'info', href: `${base}/milestones/${current.id}/submit`, cta: 'Сдать этап' };
    }
    return { text: 'Все этапы сданы — ждём завершения оплат', tone: 'neutral', href: base, cta: 'Открыть' };
}

/** Подсказка бригаде, чей отклик устарел после изменения этапов заказчиком */
export function staleResponseAction(orderId: string): NextAction & { cta: string } {
    return { text: 'Заказчик изменил этапы — обновите отклик', tone: 'warning', href: `/feed/${orderId}`, cta: 'Обновить отклик' };
}
