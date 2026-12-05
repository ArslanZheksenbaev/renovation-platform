import apiClient, { ApiResponse } from '@/lib/api';
import type { PageResponse } from '@/types/order.types';
import type {
    BrigadeRequisites,
    OrderPayments,
    PaymentMethod,
    StagePayment,
} from '@/types/payment.types';

const base = (orderId: string, milestoneId: string) =>
    `/orders/${orderId}/milestones/${milestoneId}/payment`;

export const paymentsApi = {
    /** Оплаты заказа + сводка «оплачено N ₸ из M ₸» */
    getByOrder: async (orderId: string): Promise<OrderPayments> => {
        const res = await apiClient.get<ApiResponse<OrderPayments>>(`/orders/${orderId}/payments`);
        return res.data.data;
    },

    /** Заказчик: «Оплатил». Чек необязателен */
    markPaid: async (
        orderId: string,
        milestoneId: string,
        method: PaymentMethod,
        receipt?: File | null,
    ): Promise<StagePayment> => {
        const formData = new FormData();
        formData.append('method', method);
        if (receipt) formData.append('receipt', receipt);
        const res = await apiClient.post<ApiResponse<StagePayment>>(
            `${base(orderId, milestoneId)}/mark-paid`,
            formData,
            { headers: { 'Content-Type': 'multipart/form-data' } },
        );
        return res.data.data;
    },

    /** Бригада: «Получили» */
    confirm: async (orderId: string, milestoneId: string): Promise<StagePayment> => {
        const res = await apiClient.post<ApiResponse<StagePayment>>(`${base(orderId, milestoneId)}/confirm`);
        return res.data.data;
    },

    /** Бригада: «Не получили» — открывает спор по оплате */
    dispute: async (orderId: string, milestoneId: string, reason: string): Promise<StagePayment> => {
        const res = await apiClient.post<ApiResponse<StagePayment>>(`${base(orderId, milestoneId)}/dispute`, {
            reason,
        });
        return res.data.data;
    },

    /** Короткоживущая ссылка на чек */
    getReceiptUrl: async (orderId: string, milestoneId: string): Promise<string> => {
        const res = await apiClient.get<ApiResponse<{ url: string }>>(`${base(orderId, milestoneId)}/receipt`);
        return res.data.data.url;
    },

    /** История оплат текущего пользователя */
    getMy: async (page = 0, size = 20): Promise<PageResponse<StagePayment>> => {
        const res = await apiClient.get<ApiResponse<PageResponse<StagePayment>>>('/users/me/payments', {
            params: { page, size },
        });
        return res.data.data;
    },

    /** Реквизиты бригады (только для роли BRIGADE) */
    getMyRequisites: async (): Promise<BrigadeRequisites> => {
        const res = await apiClient.get<ApiResponse<BrigadeRequisites>>('/brigades/me/requisites');
        return res.data.data;
    },

    updateMyRequisites: async (data: BrigadeRequisites): Promise<BrigadeRequisites> => {
        const res = await apiClient.put<ApiResponse<BrigadeRequisites>>('/brigades/me/requisites', data);
        return res.data.data;
    },
};
