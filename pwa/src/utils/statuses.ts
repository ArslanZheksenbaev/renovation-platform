/**
 * Единые подписи и цвета статусов (UI-кит, раздел 3 «Бейджи статусов»).
 * Цвет статуса одинаковый во всех разделах: список заказов, страница заказа, этап, договор, админка.
 */
export type BadgeTone =
    | 'neutral'      // серый: черновик, ожидает, не проверен
    | 'muted'        // приглушённый с рамкой: отменён
    | 'info'         // ждёт бригаду, на проверке, ожидает подписи
    | 'primary'      // активен, подписал заказчик
    | 'accent'       // в работе
    | 'success'      // завершён, принят, получено, подписан
    | 'warning'      // на доработке, к оплате, согласование
    | 'danger'       // спор
    | 'dangerOutline'
    | 'infoOutline';

export interface StatusMeta {
    label: string;
    tone: BadgeTone;
}

export type StatusKind = 'order' | 'milestone' | 'payment' | 'contract' | 'dispute' | 'criterion' | 'split' | 'response' | 'design';

const ORDER: Record<string, StatusMeta> = {
    DRAFT: { label: 'Черновик', tone: 'neutral' },
    PUBLISHED: { label: 'Опубликован', tone: 'info' },
    PENDING_BRIGADE: { label: 'Ждёт бригаду', tone: 'info' },
    ACTIVE: { label: 'Активен', tone: 'primary' },
    IN_PROGRESS: { label: 'В работе', tone: 'accent' },
    DISPUTED: { label: 'Спор', tone: 'danger' },
    COMPLETED: { label: 'Завершён', tone: 'success' },
    CANCELLED: { label: 'Отменён', tone: 'muted' },
};

const MILESTONE: Record<string, StatusMeta> = {
    PENDING: { label: 'Ожидает', tone: 'neutral' },
    SUBMITTED: { label: 'На проверке', tone: 'info' },
    REWORK: { label: 'На доработке', tone: 'warning' },
    CONFIRMED: { label: 'Принят', tone: 'success' },
    DISPUTED: { label: 'Спор', tone: 'danger' },
    REWORK_OVERDUE: { label: 'Просрочена доработка', tone: 'dangerOutline' },
};

const PAYMENT: Record<string, StatusMeta> = {
    NOT_DUE: { label: 'Не к оплате', tone: 'neutral' },
    DUE: { label: 'К оплате', tone: 'warning' },
    MARKED_PAID: { label: 'Отмечено оплаченным', tone: 'info' },
    CONFIRMED: { label: 'Получено', tone: 'success' },
    DISPUTED: { label: 'Спор по оплате', tone: 'danger' },
};

const CONTRACT: Record<string, StatusMeta> = {
    PENDING_FILLING: { label: 'Согласование', tone: 'warning' },
    READY_FOR_GENERATION: { label: 'Готов к формированию', tone: 'info' },
    PENDING_SIGN: { label: 'Ожидает подписи', tone: 'info' },
    CUSTOMER_SIGNED: { label: 'Подписал заказчик', tone: 'primary' },
    BRIGADE_SIGNED: { label: 'Подписала бригада', tone: 'primary' },
    FULLY_SIGNED: { label: 'Подписан', tone: 'success' },
    CANCELLED: { label: 'Отменён', tone: 'neutral' },
};

const DISPUTE: Record<string, StatusMeta> = {
    OPEN: { label: 'Открыт', tone: 'neutral' },
    NEGOTIATING: { label: 'Переговоры (48 ч)', tone: 'warning' },
    MODERATING: { label: 'У модератора', tone: 'info' },
    RESOLVED: { label: 'Решён', tone: 'success' },
    CLOSED: { label: 'Закрыт', tone: 'muted' },
};

const CRITERION: Record<string, StatusMeta> = {
    PENDING: { label: 'Не проверен', tone: 'neutral' },
    MET: { label: 'Выполнено', tone: 'success' },
    NOT_MET: { label: 'Не выполнено', tone: 'danger' },
    PROPOSED: { label: 'Предложен бригадой', tone: 'infoOutline' },
};

const SPLIT: Record<string, StatusMeta> = {
    PENDING: { label: 'Ждёт решения заказчика', tone: 'warning' },
    ACCEPTED: { label: 'Принято', tone: 'success' },
    REJECTED: { label: 'Отклонено', tone: 'danger' },
    WITHDRAWN: { label: 'Отозвано', tone: 'neutral' },
    SUPERSEDED: { label: 'Неактуально', tone: 'neutral' },
};

const RESPONSE: Record<string, StatusMeta> = {
    PENDING: { label: 'Ждёт решения заказчика', tone: 'warning' },
    SELECTED: { label: 'Вас выбрали', tone: 'success' },
    REJECTED: { label: 'Отклонён', tone: 'danger' },
    WITHDRAWN: { label: 'Отозван', tone: 'neutral' },
    CLOSED: { label: 'Заказ закрыт', tone: 'neutral' },
    EXPIRED: { label: 'Срок истёк', tone: 'neutral' },
};

const DESIGN: Record<string, StatusMeta> = {
    QUEUED: { label: 'В очереди', tone: 'info' },
    PROCESSING: { label: 'Генерируется', tone: 'info' },
    DONE: { label: 'Готово', tone: 'success' },
    FAILED: { label: 'Ошибка', tone: 'danger' },
};

const MAPS: Record<StatusKind, Record<string, StatusMeta>> = {
    order: ORDER,
    milestone: MILESTONE,
    payment: PAYMENT,
    contract: CONTRACT,
    dispute: DISPUTE,
    criterion: CRITERION,
    split: SPLIT,
    response: RESPONSE,
    design: DESIGN,
};

export function statusMeta(kind: StatusKind, status: string | null | undefined): StatusMeta {
    if (!status) return { label: '—', tone: 'neutral' };
    return MAPS[kind][status] ?? { label: status, tone: 'neutral' };
}

/** Порядок статусов спора для степпера «Открыт → Переговоры → У модератора → Решён» */
export const DISPUTE_FLOW = ['OPEN', 'NEGOTIATING', 'MODERATING', 'RESOLVED'] as const;
