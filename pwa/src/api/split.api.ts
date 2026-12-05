import apiClient, { ApiResponse } from '@/lib/api';
import type { CreateSplitProposalRequest, SplitPolicy, SplitProposal } from '@/types/order.types';

/** Согласование разбивки суммы заказа по этапам (до принятия заказа бригадой) */
export const splitApi = {
    /** Ограничения на доли этапов */
    getPolicy: async () => {
        const res = await apiClient.get<ApiResponse<SplitPolicy>>('/orders/split-policy');
        return res.data.data;
    },

    /** Предложения по заказу, новые сверху */
    list: async (orderId: string) => {
        const res = await apiClient.get<ApiResponse<SplitProposal[]>>(`/orders/${orderId}/split-proposals`);
        return res.data.data;
    },

    /** Бригада предлагает другую разбивку */
    propose: async (orderId: string, data: CreateSplitProposalRequest) => {
        const res = await apiClient.post<ApiResponse<SplitProposal>>(`/orders/${orderId}/split-proposals`, data);
        return res.data.data;
    },

    /** Заказчик принимает предложение: этапы обновляются, заказ становится активным */
    accept: async (orderId: string, proposalId: string) => {
        const res = await apiClient.post<ApiResponse<SplitProposal>>(
            `/orders/${orderId}/split-proposals/${proposalId}/accept`,
        );
        return res.data.data;
    },

    /** Заказчик отклоняет предложение */
    reject: async (orderId: string, proposalId: string, reason?: string) => {
        const res = await apiClient.post<ApiResponse<SplitProposal>>(
            `/orders/${orderId}/split-proposals/${proposalId}/reject`,
            { reason },
        );
        return res.data.data;
    },
};
