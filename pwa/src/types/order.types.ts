import type { Specialization } from '@/types/brigade.types';

export type OrderStatus =
    | 'DRAFT'
    | 'PUBLISHED'
    | 'PENDING_BRIGADE'
    | 'ACTIVE'
    | 'IN_PROGRESS'
    | 'DISPUTED'
    | 'COMPLETED'
    | 'CANCELLED';

export type MilestoneStatus =
    | 'PENDING'
    | 'SUBMITTED'
    | 'CONFIRMED'
    | 'DISPUTED'
    | 'REWORK';

// ─── Acceptance criteria (ТЗ-2) ───────────────────────────────────
export type CriterionResult = 'PENDING' | 'MET' | 'NOT_MET';
export type CriterionState = 'ACTIVE' | 'PROPOSED';

export interface MilestoneCriterion {
    id: string;
    milestoneId: string;
    text: string;
    photoRequired: boolean;
    result: CriterionResult;
    comment?: string;
    sortOrder: number;
    state: CriterionState;
    proposedText?: string;
    proposedPhotoRequired?: boolean;
}

export interface CriterionInput {
    text: string;
    photoRequired: boolean;
}

export interface CriterionReview {
    criterionId: string;
    result: 'MET' | 'NOT_MET';
    comment?: string;
}

export interface CriteriaTemplate {
    code: string;
    title: string;
    criteria: CriterionInput[];
}

export type MilestoneEventType =
    | 'MEDIA_UPLOADED' | 'SUBMITTED' | 'REVIEWED' | 'CONFIRMED' | 'AUTO_CONFIRMED'
    | 'REWORK_REQUESTED' | 'REWORK_OVERDUE' | 'DISPUTE_OPENED' | 'DISPUTE_RESOLVED'
    | 'PAYMENT_DUE' | 'PAYMENT_MARKED_PAID' | 'PAYMENT_CONFIRMED' | 'PAYMENT_DISPUTED'
    | 'PAYMENT_AMOUNT_CHANGED';

export interface MilestoneEvent {
    id: string;
    milestoneId: string;
    actorId?: string;
    type: MilestoneEventType;
    payload?: Record<string, string>;
    createdAt: string;
}


export type DisputeStatus =
    | 'OPEN'
    | 'NEGOTIATING'
    | 'MODERATING'
    | 'RESOLVED'
    | 'CLOSED';

export type MediaType = 'PHOTO' | 'VIDEO' | 'DOCUMENT';

// ─── Milestone Media ──────────────────────────────────────────────
export interface MilestoneMedia {
    id: string;
    milestoneId: string;
    uploadedBy: string;
    fileUrl: string;
    fileKey: string;
    mediaType: MediaType;
    fileSizeBytes?: number;
    createdAt: string;
    criterionId?: string;
    sha256?: string;
    exifTakenAt?: string;
    /** EXIF date is missing or earlier than the upload by more than 24h */
    exifWarning?: boolean;
}

// ─── Milestone ────────────────────────────────────────────────────
export interface Milestone {
    id: string;
    orderId: string;
    title: string;
    description?: string;
    amount: number; // в тенге
    percentOfTotal?: number;
    sortOrder: number;
    status: MilestoneStatus;
    dueDate?: string;
    submittedAt?: string;
    confirmedAt?: string;
    autoConfirmAt?: string;
    disputeReason?: string;
    media: MilestoneMedia[];
    reworkCount?: number;
    reworkDueAt?: string;
    criteria?: MilestoneCriterion[];
    createdAt: string;
    updatedAt: string;
}

// ─── Order ────────────────────────────────────────────────────────
export interface Order {
    id: string;
    customerId: string;
    customerName?: string;
    brigadeId?: string;
    brigadeName?: string;
    title: string;
    description?: string;
    address: string;
    city: string;
    totalAmount: number; // в тенге
    status: OrderStatus;
    contractUrl?: string;
    startedAt?: string;
    completedAt?: string;
    cancelledAt?: string;
    cancellationReason?: string;
    milestones?: Milestone[];
    /** Ревизия разбивки этапов: бригада отправляет её при принятии заказа */
    milestonesRevision: number;
    /** Специализации заказа (для ленты откликов) */
    specializations?: Specialization[];
    /** Публикация заказа для откликов бригад */
    publishedAt?: string | null;
    publicationExpiresAt?: string | null;
    /** Число активных откликов; приходит только заказчику-владельцу */
    responsesCount?: number | null;
    /** Непрочитанные сообщения переписки; null для админа, ленты бригады и заказов без бригады */
    unreadMessages?: number | null;
    createdAt: string;
    updatedAt: string;
}

// ─── Milestone split negotiation ───────────────────────────────────
export type SplitProposalStatus = 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'WITHDRAWN' | 'SUPERSEDED';

export interface SplitProposalItem {
    milestoneId: string;
    title: string;
    oldAmount: number;
    amount: number;
    oldDueDate?: string;
    dueDate?: string;
}

/** Предложение бригады изменить суммы (и сроки) этапов */
export interface SplitProposal {
    id: string;
    orderId: string;
    authorId: string;
    authorName?: string;
    baseRevision: number;
    status: SplitProposalStatus;
    comment?: string;
    decisionReason?: string;
    items: SplitProposalItem[];
    createdAt: string;
    decidedAt?: string;
    /** PENDING-предложение к устаревшей ревизии этапов: принять нельзя */
    stale: boolean;
}

export interface CreateSplitProposalRequest {
    baseRevision: number;
    comment?: string;
    items: { milestoneId: string; amount: number; dueDate?: string }[];
}

/** Ограничения на распределение суммы заказа по этапам */
export interface SplitPolicy {
    enabled: boolean;
    maxSharePercent: number;
    maxLastSharePercent: number;
    lastShareFromMilestones: number;
    minSharePercent: number;
    /** Включены ли публикация заказов и отклики бригад (ТЗ-4) */
    responsesEnabled: boolean;
    responsesMaxPerOrder: number;
}

// ─── Dispute ──────────────────────────────────────────────────────
export interface DisputeMessage {
    id: string;
    disputeId: string;
    senderId: string;
    senderName?: string;
    content: string;
    attachmentUrls: string[];
    createdAt: string;
}

export type DisputeType = 'MILESTONE' | 'PAYMENT';
export type DisputeOutcome =
    | 'ACCEPTED' | 'PARTIAL' | 'REWORK_REQUIRED' | 'PAYMENT_RECEIVED' | 'PAYMENT_NOT_RECEIVED';

export interface Dispute {
    id: string;
    orderId: string;
    milestoneId: string;
    type?: DisputeType;
    raisedBy: string;
    raisedByName?: string;
    description: string;
    evidenceUrls: string[];
    status: DisputeStatus;
    resolutionNotes?: string;
    resolvedBy?: string;
    resolvedAt?: string;
    messages?: DisputeMessage[];
    outcome?: DisputeOutcome;
    partialAmount?: number;
    reworkDueAt?: string;
    criterionIds?: string[];
    createdAt: string;
    updatedAt: string;
}

// ─── Request types ────────────────────────────────────────────────
export interface CreateOrderRequest {
    title: string;
    description?: string;
    address: string;
    city: string;
    totalAmount: number;
    specializations?: Specialization[];
}

export type CreateMilestonesRequest = {
    title: string;
    description?: string;
    amount: number;
    percentOfTotal?: number;
    sortOrder: number;
    dueDate?: string;
    criteria?: CriterionInput[];
}[];

export interface SubmitMilestoneRequest {
    notes?: string;
}

export interface OpenDisputeRequest {
    description: string;
    criterionIds?: string[];
}

// ─── Page response ────────────────────────────────────────────────
export interface PageResponse<T> {
    items: T[];
    total: number;
    page: number;
    size: number;
}

export interface OrdersFilter {
    status?: OrderStatus;
    page?: number;
    size?: number;
    search?: string;
}

// ─── Отклики бригад на заказы (ТЗ-4) ──────────────────────────────
export type OrderResponseStatus = 'PENDING' | 'SELECTED' | 'REJECTED' | 'WITHDRAWN' | 'CLOSED' | 'EXPIRED';

export interface OrderResponseBrigade {
    userId: string;
    profileId: string | null;
    fullName: string;
    avatarUrl: string | null;
    isVerified: boolean;
    rating: number;
    reviewsCount: number;
    totalOrders: number;
    experienceYears: number | null;
    specializations: Specialization[];
}

export interface OrderResponseItem {
    milestoneId: string;
    title: string;
    oldAmount: number;
    amount: number;
    oldDueDate: string | null;
    dueDate: string | null;
}

export interface OrderResponse {
    id: string;
    orderId: string;
    orderTitle: string;
    orderCity: string;
    orderTotalAmount: number;
    orderStatus: OrderStatus;
    brigade: OrderResponseBrigade;
    /** true — бригада согласна с разбивкой заказчика (items пустой) */
    agreesWithCustomerSplit: boolean;
    items: OrderResponseItem[];
    comment: string | null;
    status: OrderResponseStatus;
    /** PENDING-отклик к устаревшей ревизии этапов: выбрать нельзя */
    stale: boolean;
    baseRevision: number;
    decisionReason: string | null;
    createdAt: string;
    updatedAt: string | null;
    decidedAt: string | null;
}

export interface CreateOrderResponseRequest {
    baseRevision: number;
    items?: { milestoneId: string; amount: number; dueDate?: string }[] | null;
    comment?: string | null;
}

export interface OrderFeedListItem {
    id: string;
    title: string;
    city: string;
    totalAmount: number;
    specializations: Specialization[];
    milestonesCount: number;
    publishedAt: string;
    publicationExpiresAt: string;
    responsesCount: number;
    responsesOpen: boolean;
    myResponseStatus: OrderResponseStatus | null;
    customerFirstName: string;
}

export interface OrderFeedDetail {
    id: string;
    title: string;
    description: string | null;
    city: string;
    totalAmount: number;
    specializations: Specialization[];
    milestones: Milestone[];
    milestonesRevision: number;
    publishedAt: string | null;
    publicationExpiresAt: string | null;
    status: OrderStatus;
    responsesCount: number;
    responsesOpen: boolean;
    customer: { firstName: string; memberSince: string; completedOrders: number };
    myResponse: OrderResponse | null;
}

export interface OrderFeedFilter {
    city?: string;
    specializations?: Specialization[];
    anySpecialization?: boolean;
    sort?: 'new' | 'amount';
    page?: number;
    size?: number;
}
