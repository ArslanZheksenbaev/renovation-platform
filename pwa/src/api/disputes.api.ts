import apiClient, { ApiResponse } from '@/lib/api';
import type { DisputeOutcome, Dispute, DisputeMessage, PageResponse } from '@/types/order.types';

export interface ResolveDisputeRequest {
    resolutionNotes: string;
    confirmMilestone?: boolean;
    outcome?: DisputeOutcome;
    partialAmount?: number;
    reworkDueAt?: string;
}

/** Бэкенд: raisedById / raisedByName, текст сообщения в поле message */
type RawMessage = Omit<DisputeMessage, 'content'> & { message?: string; content?: string };
type RawDispute = Omit<Dispute, 'raisedBy' | 'messages'> & { raisedById?: string; raisedBy?: string; messages?: RawMessage[] };

function normalizeMessage(m: RawMessage): DisputeMessage {
    return { ...m, content: m.content ?? m.message ?? '', attachmentUrls: m.attachmentUrls ?? [] };
}

function normalizeDispute(d: RawDispute): Dispute {
    return {
        ...d,
        raisedBy: d.raisedBy ?? d.raisedById ?? '',
        evidenceUrls: d.evidenceUrls ?? [],
        partialAmount: d.partialAmount != null ? Number(d.partialAmount) : undefined,
        messages: (d.messages ?? []).map(normalizeMessage),
    } as Dispute;
}

export const disputesApi = {
    /** Споры текущего пользователя (администратор видит все) */
    getAll: async (page = 0, size = 20) => {
        const res = await apiClient.get<ApiResponse<PageResponse<RawDispute>>>('/disputes', { params: { page, size } });
        return { ...res.data.data, items: (res.data.data.items ?? []).map(normalizeDispute) };
    },

    /** Спор с перепиской */
    getById: async (id: string) => {
        const res = await apiClient.get<ApiResponse<RawDispute>>(`/disputes/${id}`);
        return normalizeDispute(res.data.data);
    },

    /** Сообщение в переписку спора */
    sendMessage: async (disputeId: string, message: string, attachmentUrls?: string[]) => {
        const res = await apiClient.post<ApiResponse<RawMessage>>(`/disputes/${disputeId}/messages`, { message, attachmentUrls });
        return normalizeMessage(res.data.data);
    },

    /**
     * Решение администратора. Обоснование обязательно.
     * MILESTONE: outcome ACCEPTED | PARTIAL (partialAmount) | REWORK_REQUIRED (reworkDueAt).
     * PAYMENT: outcome PAYMENT_RECEIVED | PAYMENT_NOT_RECEIVED.
     */
    resolve: async (disputeId: string, decision: ResolveDisputeRequest) => {
        const res = await apiClient.post<ApiResponse<RawDispute>>(`/disputes/${disputeId}/resolve`, decision);
        return normalizeDispute(res.data.data);
    },
};
