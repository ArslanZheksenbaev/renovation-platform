import apiClient, { ApiResponse } from '@/lib/api';
import type {
    Order,
    CreateOrderRequest,
    CreateMilestonesRequest,
    OrdersFilter,
    PageResponse,
} from '@/types/order.types';

export const ordersApi = {
    /** Получить список заказов (фильтрация по роли автоматически на бэкенде) */
    getAll: async (filter: OrdersFilter = {}) => {
        const params: Record<string, unknown> = { page: 0, size: 20, ...filter };
        const res = await apiClient.get<ApiResponse<PageResponse<Order>>>('/orders', { params });
        return res.data.data;
    },

    /** Получить один заказ по ID */
    getById: async (id: string) => {
        const res = await apiClient.get<ApiResponse<Order>>(`/orders/${id}`);
        return res.data.data;
    },

    /** Создать новый заказ */
    create: async (data: CreateOrderRequest) => {
        const res = await apiClient.post<ApiResponse<Order>>('/orders', data);
        return res.data.data;
    },

    /** Обновить заказ (только статус DRAFT) */
    update: async (id: string, data: Partial<CreateOrderRequest>) => {
        const res = await apiClient.put<ApiResponse<Order>>(`/orders/${id}`, data);
        return res.data.data;
    },

    /** Удалить черновик */
    delete: async (id: string) => {
        await apiClient.delete(`/orders/${id}`);
    },

    /** Назначить бригаду на заказ */
    assignBrigade: async (orderId: string, brigadeUserId: string) => {
        const res = await apiClient.post<ApiResponse<Order>>(
            `/orders/${orderId}/assign-brigade`,
            { brigadeUserId },
        );
        return res.data.data;
    },

    /** Бригада принимает заказ с той разбивкой этапов, которую видела (milestonesRevision) */
    accept: async (orderId: string, milestonesRevision: number) => {
        const res = await apiClient.post<ApiResponse<Order>>(`/orders/${orderId}/accept`, {
            milestonesRevision,
        });
        return res.data.data;
    },

    /** Бригада отклоняет заказ */
    reject: async (orderId: string, reason?: string) => {
        const res = await apiClient.post<ApiResponse<Order>>(`/orders/${orderId}/reject`, {
            reason,
        });
        return res.data.data;
    },

    /** Отменить заказ */
    cancel: async (orderId: string, reason?: string) => {
        const res = await apiClient.post<ApiResponse<Order>>(`/orders/${orderId}/cancel`, {
            reason,
        });
        return res.data.data;
    },

    /** Загрузить PDF договора */
    uploadContract: async (orderId: string, file: File) => {
        const formData = new FormData();
        formData.append('file', file);
        const res = await apiClient.post<ApiResponse<{ contractUrl: string }>>(
            `/orders/${orderId}/contract`,
            formData,
            { headers: { 'Content-Type': 'multipart/form-data' } },
        );
        return res.data.data;
    },

    /** Разобрать договор через AI */
    parseContract: async (orderId: string) => {
        const res = await apiClient.post<
            ApiResponse<{ title: string; description: string; estimatedPercent: number }[]>
        >(`/orders/${orderId}/parse-contract`);
        return res.data.data;
    },

    /** Опубликовать черновик для откликов бригад */
    publish: async (orderId: string) => {
        const res = await apiClient.post<ApiResponse<Order>>(`/orders/${orderId}/publish`);
        return res.data.data;
    },

    /** Снять заказ с публикации (возврат в черновик, отклики закрываются) */
    unpublish: async (orderId: string) => {
        const res = await apiClient.post<ApiResponse<Order>>(`/orders/${orderId}/unpublish`);
        return res.data.data;
    },

    /** Создать этапы (batch) */
    createMilestones: async (orderId: string, data: CreateMilestonesRequest) => {
        const res = await apiClient.post<ApiResponse<Order['milestones']>>(
            `/orders/${orderId}/milestones`,
            data,
        );
        return res.data.data;
    },
};
