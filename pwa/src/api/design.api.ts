import apiClient, { ApiResponse } from '@/lib/api';
import type {
    CreateDesignInput,
    DesignGeneration,
    DesignListPage,
    DesignQuota,
    DesignStyle,
    DesignSubscription,
} from '@/types/design.types';

/** Генерация дизайна интерьера (ТЗ-9). Idempotency-Key подставляет интерцептор apiClient. */
export const designApi = {
    styles: async () => {
        const res = await apiClient.get<ApiResponse<DesignStyle[]>>('/design/styles');
        return res.data.data;
    },

    quota: async () => {
        const res = await apiClient.get<ApiResponse<DesignQuota>>('/design/quota');
        return res.data.data;
    },

    create: async (input: CreateDesignInput) => {
        const fd = new FormData();
        if (input.photo) fd.append('photo', input.photo);
        else if (input.sourceGenerationId) fd.append('sourceGenerationId', input.sourceGenerationId);
        fd.append('roomType', input.roomType);
        fd.append('styleCode', input.styleCode);
        fd.append('lengthM', String(input.lengthM));
        fd.append('widthM', String(input.widthM));
        fd.append('heightM', String(input.heightM));
        const prompt = input.prompt?.trim();
        if (prompt) fd.append('prompt', prompt);
        const res = await apiClient.post<ApiResponse<DesignGeneration>>('/design/generations', fd, {
            headers: {
                'Content-Type': 'multipart/form-data',
                ...(input.idempotencyKey ? { 'Idempotency-Key': input.idempotencyKey } : {}),
            },
            timeout: 120_000,
        });
        return res.data.data;
    },

    list: async (page = 0, size = 20) => {
        const res = await apiClient.get<ApiResponse<DesignListPage>>('/design/generations', { params: { page, size } });
        return res.data.data;
    },

    get: async (id: string) => {
        const res = await apiClient.get<ApiResponse<DesignGeneration>>(`/design/generations/${id}`);
        return res.data.data;
    },

    remove: async (id: string) => {
        await apiClient.delete(`/design/generations/${id}`);
    },

    // ─── Админ ────────────────────────────────────────────────
    adminSubscriptions: async (email: string) => {
        const res = await apiClient.get<ApiResponse<DesignSubscription[]>>('/admin/design/subscriptions', { params: { email } });
        return res.data.data;
    },

    adminGrant: async (data: { email: string; days: number; comment?: string }) => {
        const res = await apiClient.post<ApiResponse<DesignSubscription>>('/admin/design/subscriptions', data);
        return res.data.data;
    },

    adminRevoke: async (id: string, comment?: string) => {
        const res = await apiClient.post<ApiResponse<DesignSubscription>>(`/admin/design/subscriptions/${id}/revoke`, { comment });
        return res.data.data;
    },
};
