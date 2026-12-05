export type InvoiceStatus =
    | 'CREATING'
    | 'PENDING'
    | 'PAID'
    | 'EXPIRED'
    | 'CANCELLED'
    | 'CREATION_FAILED';

export interface Invoice {
    id: string;
    milestoneId: string;
    orderId: string;
    kaspiInvoiceId?: string;
    amount: number;
    status: InvoiceStatus;
    expiresAt?: string;
    paidAt?: string;
    createdAt: string;
}
