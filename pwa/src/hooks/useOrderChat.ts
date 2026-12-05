'use client';

import type React from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { chatApi } from '@/api/chat.api';
import { orderKeys } from '@/hooks/useOrders';
import { notificationKeys } from '@/hooks/useNotifications';
import { useAuthStore } from '@/store/auth';
import type { GetMessagesParams } from '@/types/chat.types';

export const chatKeys = {
    all: ['order-chat'] as const,
    summary: (orderId: string) => [...chatKeys.all, orderId, 'summary'] as const,
    messages: (orderId: string, params: GetMessagesParams) => [...chatKeys.all, orderId, 'messages', params] as const,
};

export const CHAT_POLL_MS = 10_000;

/** Сводка: решает, показывать ли кнопку «Переписка» и можно ли писать */
export function useChatSummary(orderId: string | null, opts: { poll?: boolean } = {}) {
    const isAuthenticated = useAuthStore((s) => s.isAuthenticated);
    return useQuery({
        queryKey: chatKeys.summary(orderId!),
        queryFn: () => chatApi.getSummary(orderId!),
        enabled: !!orderId && isAuthenticated,
        staleTime: 15_000,
        refetchInterval: opts.poll ? CHAT_POLL_MS : false,
        refetchIntervalInBackground: false,
    });
}

/**
 * Опрос сообщений. Ключ запроса стабильный, курсор `after` читается из ref в queryFn:
 * новое сообщение не вызывает лишний запрос, а явный refetch (после отправки) берёт актуальный курсор.
 */
export function useChatPoll(orderId: string, afterRef: React.RefObject<string | null>, enabled: boolean) {
    return useQuery({
        queryKey: [...chatKeys.all, orderId, 'poll'],
        queryFn: () => chatApi.getMessages(orderId, afterRef.current ? { after: afterRef.current } : {}),
        enabled,
        refetchInterval: CHAT_POLL_MS,
        refetchIntervalInBackground: false,
        gcTime: 0,
        staleTime: 0,
    });
}

export function useSendChatMessage(orderId: string) {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: ({ text, files }: { text: string; files: File[] }) => chatApi.send(orderId, text, files),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: chatKeys.summary(orderId) });
        },
    });
}

export function useMarkChatRead(orderId: string) {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: () => chatApi.markRead(orderId),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: chatKeys.summary(orderId) });
            queryClient.invalidateQueries({ queryKey: orderKeys.lists() });
            queryClient.invalidateQueries({ queryKey: notificationKeys.all });
        },
    });
}
