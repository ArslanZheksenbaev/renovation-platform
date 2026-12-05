// ─── Acts and the document package (TZ-3, sections 6-7) ───────────────────────
export type AcceptanceMethod = 'MANUAL' | 'AUTO' | 'DISPUTE';

export interface MilestoneAct {
    id: string;
    milestoneId: string;
    milestoneTitle: string | null;
    number: string;
    acceptanceMethod: AcceptanceMethod;
    sha256: string;
    generatedAt: string;
}

export const ACCEPTANCE_METHOD_LABELS: Record<AcceptanceMethod, string> = {
    MANUAL: 'принят заказчиком',
    AUTO: 'принят автоматически (48 ч)',
    DISPUTE: 'принят решением по спору',
};
