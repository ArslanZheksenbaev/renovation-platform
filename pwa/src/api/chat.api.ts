import apiClient, { ApiResponse } from '@/lib/api';
import type { GetMessagesParams, OrderChatSummary, OrderMessage, OrderMessagesPage } from '@/types/chat.types';

const base = (orderId: string) => `/orders/${orderId}/chat`;

export const chatApi = {
    getSummary: async (orderId: string): Promise<OrderChatSummary> => {
        const res = await apiClient.get<ApiResponse<OrderChatSummary>>(base(orderId));
        return res.data.data;
    },

    getMessages: async (orderId: string, params: GetMessagesParams = {}): Promise<OrderMessagesPage> => {
        const res = await apiClient.get<ApiResponse<OrderMessagesPage>>(`${base(orderId)}/messages`, { params });
        return res.data.data;
    },

    send: async (orderId: string, text: string, files: File[]): Promise<OrderMessage> => {
        const formData = new FormData();
        if (text) formData.append('text', text);
        files.forEach((f) => formData.append('files', f));
        const res = await apiClient.post<ApiResponse<OrderMessage>>(`${base(orderId)}/messages`, formData, {
            headers: { 'Content-Type': 'multipart/form-data' },
        });
        return res.data.data;
    },

    markRead: async (orderId: string): Promise<void> => {
        await apiClient.post(`${base(orderId)}/read`);
    },
};
