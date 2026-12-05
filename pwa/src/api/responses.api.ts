import apiClient, { ApiResponse } from '@/lib/api';
import type {
    CreateOrderResponseRequest,
    Order,
    OrderFeedDetail,
    OrderFeedFilter,
    OrderFeedListItem,
    OrderResponse,
    OrderResponseStatus,
    PageResponse,
} from '@/types/order.types';

/** Отклики бригад на опубликованные заказы (ТЗ-4) */
export const responsesApi = {
    /** Лента опубликованных заказов (верифицированная бригада) */
    feed: async (filter: OrderFeedFilter = {}) => {
        const { specializations, ...rest } = filter;
        const params: Record<string, unknown> = { page: 0, size: 20, ...rest };
        if (specializations?.length) params.specializations = specializations.join(',');
        const res = await apiClient.get<ApiResponse<PageResponse<OrderFeedListItem>>>('/orders/feed', { params });
        return res.data.data;
    },

    /** Карточка заказа из ленты: без адреса и контактов + мой отклик */
    feedDetail: async (id: string) => {
        const res = await apiClient.get<ApiResponse<OrderFeedDetail>>(`/orders/feed/${id}`);
        return res.data.data;
    },

    /** Создать или обновить свой активный отклик */
    respond: async (orderId: string, data: CreateOrderResponseRequest) => {
        const res = await apiClient.post<ApiResponse<OrderResponse>>(`/orders/${orderId}/responses`, data);
        return res.data.data;
    },

    /** Отозвать свой отклик */
    withdraw: async (orderId: string) => {
        const res = await apiClient.post<ApiResponse<OrderResponse>>(`/orders/${orderId}/responses/mine/withdraw`);
        return res.data.data;
    },

    /** Заказчик — все отклики заказа; бригада — только свой */
    listForOrder: async (orderId: string) => {
        const res = await apiClient.get<ApiResponse<OrderResponse[]>>(`/orders/${orderId}/responses`);
        return res.data.data;
    },

    /** Заказчик выбирает отклик: заказ становится активным */
    select: async (orderId: string, responseId: string) => {
        const res = await apiClient.post<ApiResponse<Order>>(`/orders/${orderId}/responses/${responseId}/select`);
        return res.data.data;
    },

    /** Заказчик отклоняет отклик */
    reject: async (orderId: string, responseId: string, reason?: string) => {
        const res = await apiClient.post<ApiResponse<OrderResponse>>(
            `/orders/${orderId}/responses/${responseId}/reject`,
            { reason },
        );
        return res.data.data;
    },

    /** Мои отклики по всем заказам */
    mine: async (filter: { status?: OrderResponseStatus; page?: number; size?: number } = {}) => {
        const params = { page: 0, size: 20, ...filter };
        const res = await apiClient.get<ApiResponse<PageResponse<OrderResponse>>>('/responses/mine', { params });
        return res.data.data;
    },
};
