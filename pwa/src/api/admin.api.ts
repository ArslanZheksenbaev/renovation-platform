import { normalizeBrigade } from '@/api/brigades.api';
import apiClient, { ApiResponse } from '@/lib/api';
import type { PageResponse, Dispute } from '@/types/order.types';
import type { BrigadeProfile } from '@/types/brigade.types';

export const adminApi = {
    /** Список бригад, ожидающих верификации */
    getPendingBrigades: async (page = 0, size = 20): Promise<PageResponse<BrigadeProfile>> => {
        const res = await apiClient.get<ApiResponse<PageResponse<Parameters<typeof normalizeBrigade>[0]>>>(
            '/admin/brigades/pending',
            { params: { page, size } },
        );
        return { ...res.data.data, items: (res.data.data.items ?? []).map(normalizeBrigade) };
    },

    /** Верифицировать бригаду */
    verifyBrigade: async (brigadeProfileId: string): Promise<void> => {
        await apiClient.post(`/admin/brigades/${brigadeProfileId}/verify`);
    },
};
