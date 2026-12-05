// ─── Contract Status ──────────────────────────────────────────────────────────
export type ContractStatus =
    | 'PENDING_FILLING' // negotiation: both parties edit and approve (TZ-3)
    | 'READY_FOR_GENERATION'
    | 'PENDING_SIGN'
    | 'CUSTOMER_SIGNED'
    | 'BRIGADE_SIGNED'
    | 'FULLY_SIGNED'
    | 'CANCELLED';

// ─── Contract DTO (mirrors backend ContractDto record) ────────────────────────
export interface Contract {
    id: string;
    orderId: string;
    number: string;
    /** Grows on every change; a party approves exactly the revision it has seen */
    revision: number;

    // Customer fields
    customerFullName: string | null;
    customerIin: string | null;
    customerPhone: string | null;
    customerAddress: string | null;

    // Brigade fields
    brigadeFullName: string | null;
    brigadeIin: string | null;
    brigadePhone: string | null;
    brigadeCompanyName: string | null;

    // Terms
    workDescription: string | null;
    workAddress: string | null;
    workCity: string | null;
    totalAmount: number | null;
    startDate: string | null; // ISO date
    endDate: string | null;   // ISO date
    warrantyMonths: number | null;
    penaltyPercent: number | null;
    specialConditions: string | null;

    // Negotiation & signing
    status: ContractStatus;
    customerApproved: boolean;
    brigadeApproved: boolean;
    pdfRevision: number | null;
    pdfSha256: string | null;
    signedPdfAvailable: boolean;
    customerSignedAt: string | null; // ISO datetime
    brigadeSignedAt: string | null;  // ISO datetime

    createdAt: string;
}

/** Editable fields. Only changed fields are sent; '' clears a text field. */
export interface ContractEditableFields {
    customerFullName?: string;
    customerIin?: string;
    customerAddress?: string;
    brigadeFullName?: string;
    brigadeIin?: string;
    brigadeCompanyName?: string;
    workDescription?: string;
    workAddress?: string;
    workCity?: string;
    startDate?: string;
    endDate?: string;
    warrantyMonths?: number;
    penaltyPercent?: number;
    specialConditions?: string;
}

export interface UpdateContractRequest extends ContractEditableFields {
    baseRevision: number;
    comment?: string;
}

// ─── History ──────────────────────────────────────────────────────────────────
export type ContractChangeAction = 'CREATED' | 'EDITED' | 'APPROVED' | 'REOPENED' | 'SIGNED';
export type ContractParty = 'CUSTOMER' | 'BRIGADE' | 'SYSTEM';

export interface ContractFieldChange {
    field: keyof ContractEditableFields;
    oldValue: string | null;
    newValue: string | null;
}

export interface ContractChange {
    id: string;
    revision: number;
    authorId: string | null;
    authorRole: ContractParty;
    action: ContractChangeAction;
    changes: ContractFieldChange[] | null;
    comment: string | null;
    createdAt: string;
}

export const CONTRACT_FIELD_LABELS: Record<keyof ContractEditableFields, string> = {
    customerFullName: 'ФИО заказчика',
    customerIin: 'ИИН заказчика',
    customerAddress: 'Адрес заказчика',
    brigadeFullName: 'ФИО подрядчика',
    brigadeIin: 'ИИН подрядчика',
    brigadeCompanyName: 'Название компании (ИП/ТОО)',
    workDescription: 'Описание работ',
    workAddress: 'Адрес объекта',
    workCity: 'Город',
    startDate: 'Дата начала',
    endDate: 'Дата окончания',
    warrantyMonths: 'Гарантия, мес.',
    penaltyPercent: 'Неустойка, % в день',
    specialConditions: 'Особые условия',
};

// ─── Response types ───────────────────────────────────────────────────────────
export interface SignRequestResponse {
    message: string;
}

export interface PdfUrlResponse {
    pdfUrl: string;
}
