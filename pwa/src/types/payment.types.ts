// ─── Прямые оплаты по этапам (ТЗ-1) ─────────────────────────────────
// Платформа не хранит деньги: заказчик платит бригаде напрямую,
// платформа фиксирует факт оплаты и получения.

export type PaymentStatus = 'NOT_DUE' | 'DUE' | 'MARKED_PAID' | 'CONFIRMED' | 'DISPUTED';

export type PaymentMethod = 'KASPI_TRANSFER' | 'BANK_TRANSFER' | 'CASH';

export type PaymentConfirmedBy = 'BRIGADE' | 'AUTO' | 'ADMIN' | 'MIGRATION';

export interface BrigadeRequisites {
    kaspiPhone?: string | null;
    iban?: string | null;
}

export interface StagePayment {
    id: string;
    orderId: string;
    milestoneId: string;
    milestoneTitle: string;
    milestoneSortOrder: number;
    amount: number; // в тенге
    status: PaymentStatus;
    method?: PaymentMethod;
    hasReceipt: boolean;
    dueAt?: string;
    markedPaidAt?: string;
    confirmedAt?: string;
    autoConfirmAt?: string;
    confirmedBy?: PaymentConfirmedBy;
    /** Только для заказчика и только в статусе DUE */
    brigadeRequisites?: BrigadeRequisites;
}

export interface OrderPayments {
    payments: StagePayment[];
    paidAmount: number;
    totalAmount: number;
    acceptedStages: number;
    totalStages: number;
}

export const PAYMENT_STATUS_LABELS: Record<PaymentStatus, string> = {
    NOT_DUE: 'Этап ещё не принят',
    DUE: 'Ожидает оплаты',
    MARKED_PAID: 'Заказчик оплатил, ждём подтверждения',
    CONFIRMED: 'Оплата получена',
    DISPUTED: 'Спор по оплате',
};

export const PAYMENT_METHOD_LABELS: Record<PaymentMethod, string> = {
    KASPI_TRANSFER: 'Перевод Kaspi',
    BANK_TRANSFER: 'Банковский перевод',
    CASH: 'Наличные',
};

/** Способы, которые заказчик может выбрать сейчас. CASH временно отключён и остаётся только для старых оплат */
export const SELECTABLE_PAYMENT_METHODS: PaymentMethod[] = ['KASPI_TRANSFER', 'BANK_TRANSFER'];
