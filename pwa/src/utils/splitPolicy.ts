import type { SplitPolicy } from '@/types/order.types';

/** Значения по умолчанию на бэкенде (stroycheck.milestones.split.*), пока политика не загружена */
export const DEFAULT_SPLIT_POLICY: SplitPolicy = {
    enabled: true,
    maxSharePercent: 60,
    maxLastSharePercent: 40,
    lastShareFromMilestones: 3,
    minSharePercent: 3,
    responsesEnabled: true,
    responsesMaxPerOrder: 15,
};

export function sharePercent(amount: number, total: number): number {
    return total > 0 ? (amount * 100) / total : 0;
}

function fmt(p: number): string {
    return p.toLocaleString('ru-RU', { maximumFractionDigits: 1 });
}

/**
 * Та же проверка долей, что и на бэкенде (MilestoneSplitPolicy).
 * @returns текст первой ошибки или null, если разбивка допустима
 */
export function checkSplit(
    items: { title: string; amount: number }[],
    total: number,
    policy: SplitPolicy = DEFAULT_SPLIT_POLICY,
): string | null {
    const n = items.length;
    if (!policy.enabled || n < 2 || total <= 0) return null;

    const checkMin = policy.minSharePercent > 0 && policy.minSharePercent * n <= 100;
    for (let i = 0; i < n; i++) {
        const name = items[i].title || `Этап ${i + 1}`;
        const amount = items[i].amount || 0;
        if (amount * 100 > total * policy.maxSharePercent) {
            return `«${name}» — ${fmt(sharePercent(amount, total))}% суммы заказа. Один этап — не больше ${policy.maxSharePercent}%.`;
        }
        if (checkMin && amount * 100 < total * policy.minSharePercent) {
            return `«${name}» — ${fmt(sharePercent(amount, total))}% суммы заказа. Каждый этап — не меньше ${policy.minSharePercent}%.`;
        }
    }
    if (n >= policy.lastShareFromMilestones) {
        const last = items[n - 1];
        const amount = last.amount || 0;
        if (amount * 100 > total * policy.maxLastSharePercent) {
            return `Последний этап «${last.title || `Этап ${n}`}» — ${fmt(sharePercent(amount, total))}% суммы заказа. Он может быть не больше ${policy.maxLastSharePercent}%, чтобы основная работа не оплачивалась в самом конце.`;
        }
    }
    return null;
}

/** Код ошибки бэкенда «этапы изменились» (409) */
export const MILESTONES_CHANGED_CODE = 'ORDER_006';

export function apiErrorCode(err: unknown): string | undefined {
    return (err as { response?: { data?: { code?: string } } })?.response?.data?.code;
}

/** Русские тексты по кодам ошибок бэкенда; ключ — поле code ответа */
const API_ERRORS: Record<string, string> = {
    ORDER_006: 'Заказчик изменил этапы, пока вы их смотрели. Проверьте новые суммы.',
    ORDER_008: 'Предложение уже рассмотрено.',
    ORDER_010: 'Предложение не меняет текущую разбивку.',
    ORDER_012: 'На этот заказ уже набрано максимум откликов.',
    ORDER_013: 'У вас слишком много активных откликов. Отзовите ненужные и попробуйте снова.',
    ORDER_014: 'Отклик не найден.',
    ORDER_015: 'Отклик уже рассмотрен или отозван. Обновите страницу.',
    ORDER_016: 'Заказчик отклонил ваш отклик. Откликнуться снова можно, только если заказ опубликуют заново.',
    ORDER_005: 'Сумма по этапам должна быть равна сумме заказа.',
    ORDER_002: 'Действие недоступно в текущем статусе заказа. Обновите страницу.',
    GENERAL_007: 'Заказ только что изменился. Обновите страницу и повторите.',
    GENERAL_001: 'Нет доступа к этому действию.',
    BRIGADE_002: 'Бригада не верифицирована.',
    MILESTONE_007: 'Сумма распределена по этапам слишком неравномерно.',
};

export const BRIGADE_NOT_VERIFIED_CODE = 'BRIGADE_002';

export function apiErrorMessage(err: unknown, fallback: string): string {
    const e = err as { response?: { data?: { code?: string; message?: string } } };
    const code = e?.response?.data?.code;
    if (code === 'ORDER_011') {
        // Причины перечислены в message через «; » и приходят с бэкенда
        const reasons = e?.response?.data?.message;
        return reasons ? `Заказ нельзя опубликовать: ${reasons}` : 'Заказ нельзя опубликовать: проверьте этапы, критерии приёмки и специализации.';
    }
    if (code && API_ERRORS[code]) return API_ERRORS[code];
    return e?.response?.data?.message || fallback;
}
