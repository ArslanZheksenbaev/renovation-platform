import apiClient, { ApiResponse } from '@/lib/api';
import type { Invoice } from '@/types/invoice.types';

export const invoicesApi = {
    /** Бригадир выставляет счёт Kaspi за подтверждённый этап */
    create: async (milestoneId: string): Promise<Invoice> => {
        const res = await apiClient.post<ApiResponse<Invoice>>(
            `/invoices/milestone/${milestoneId}`,
        );
        return res.data.data;
    },

    /** Получить счёт по ID этапа */
    getByMilestone: async (milestoneId: string): Promise<Invoice> => {
        const res = await apiClient.get<ApiResponse<Invoice>>(
            `/invoices/milestone/${milestoneId}`,
        );
        return res.data.data;
    },
};
