import apiClient from '@/lib/api';
import type { PageResponse } from '@/types/order.types';

export type NotifType = 'ORDER' | 'MILESTONE' | 'REVIEW' | 'DISPUTE' | 'PAYMENT' | 'CHAT' | 'DESIGN' | 'SYSTEM';

export interface NotificationDto {
    id: string;
    type: NotifType;
    title: string;
    body: string;
    isRead: boolean;
    createdAt: string;
    link?: string;
}

export const notificationsApi = {
    getAll: async (page = 0, size = 20) => {
        // NotificationController отвечает без обёртки ApiResponse
        const res = await apiClient.get<PageResponse<NotificationDto>>('/notifications', {
            params: { page, size },
        });
        return res.data;
    },

    getUnreadCount: async () => {
        const res = await apiClient.get<{ unreadCount: number }>('/notifications/unread-count');
        return res.data.unreadCount;
    },

    markRead: async (id: string) => {
        await apiClient.put(`/notifications/${id}/read`);
    },

    markAllRead: async () => {
        await apiClient.put('/notifications/read-all');
    },

    subscribePush: async (endpoint: string, p256dh: string, auth: string) => {
        await apiClient.post('/notifications/push-subscription', {
            endpoint,
            p256dh,
            auth,
        });
    },

    unsubscribePush: async (endpoint: string) => {
        await apiClient.delete('/notifications/push-subscription', {
            params: { endpoint },
        });
    },
};
