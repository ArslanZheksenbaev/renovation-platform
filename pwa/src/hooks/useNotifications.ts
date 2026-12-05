import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { notificationsApi } from '@/api/notifications.api';
import { useAuthStore } from '@/store/auth';

export const notificationKeys = {
    all: ['notifications'] as const,
    list: (page: number) => [...notificationKeys.all, 'list', page] as const,
    unreadCount: () => [...notificationKeys.all, 'unreadCount'] as const,
};

export function useNotifications(page = 0, size = 20) {
    const { isAuthenticated } = useAuthStore();
    return useQuery({
        queryKey: notificationKeys.list(page),
        queryFn: () => notificationsApi.getAll(page, size),
        enabled: isAuthenticated,
        refetchInterval: 60000, // Refetch every 1 min to keep list updated
    });
}

export function useUnreadCount() {
    const { isAuthenticated } = useAuthStore();
    return useQuery({
        queryKey: notificationKeys.unreadCount(),
        queryFn: notificationsApi.getUnreadCount,
        enabled: isAuthenticated,
        refetchInterval: 30000, // Refetch every 30s to keep badge updated
    });
}

export function useMarkNotificationRead() {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: notificationsApi.markRead,
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: notificationKeys.all });
        },
    });
}

export function useMarkAllNotificationsRead() {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: notificationsApi.markAllRead,
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: notificationKeys.all });
        },
    });
}
