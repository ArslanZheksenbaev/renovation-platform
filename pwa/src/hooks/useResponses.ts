'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { track } from '@/lib/analytics/analytics';
import { responsesApi } from '@/api/responses.api';
import { contractKeys } from '@/hooks/useContracts';
import { orderKeys } from '@/hooks/useOrders';
import type { CreateOrderResponseRequest, OrderFeedFilter, OrderResponseStatus } from '@/types/order.types';

export const responseKeys = {
    all: ['responses'] as const,
    feed: (filter: OrderFeedFilter) => [...responseKeys.all, 'feed', filter] as const,
    feedDetail: (id: string) => [...responseKeys.all, 'feed-detail', id] as const,
    forOrder: (orderId: string) => [...responseKeys.all, 'order', orderId] as const,
    mine: (status?: OrderResponseStatus) => [...responseKeys.all, 'mine', status ?? 'all'] as const,
};

// ─── Бригада ───────────────────────────────────────────────────────────────────
export function useFeed(filter: OrderFeedFilter, enabled = true) {
    return useQuery({
        queryKey: responseKeys.feed(filter),
        queryFn: () => responsesApi.feed(filter),
        enabled,
        staleTime: 30_000,
        retry: false,
    });
}

export function useFeedDetail(id: string | null) {
    return useQuery({
        queryKey: responseKeys.feedDetail(id!),
        queryFn: () => responsesApi.feedDetail(id!),
        enabled: !!id,
        staleTime: 15_000,
        retry: false,
    });
}

export function useMyResponses(status?: OrderResponseStatus) {
    return useQuery({
        queryKey: responseKeys.mine(status),
        queryFn: () => responsesApi.mine({ status, size: 100 }),
        staleTime: 15_000,
    });
}

function useInvalidateBrigade(orderId: string) {
    const queryClient = useQueryClient();
    return () => {
        queryClient.invalidateQueries({ queryKey: responseKeys.all });
        queryClient.invalidateQueries({ queryKey: orderKeys.detail(orderId) });
    };
}

export function useRespond(orderId: string) {
    const invalidate = useInvalidateBrigade(orderId);
    return useMutation({
        mutationFn: (data: CreateOrderResponseRequest) => responsesApi.respond(orderId, data),
        onSuccess: (_res, data) => {
            invalidate();
            track({ name: 'response_submit', kind: data.items?.length ? 'own_split' : 'agree' });
        },
    });
}

export function useWithdrawResponse(orderId: string) {
    const invalidate = useInvalidateBrigade(orderId);
    return useMutation({
        mutationFn: () => responsesApi.withdraw(orderId),
        onSuccess: invalidate,
    });
}

// ─── Заказчик ──────────────────────────────────────────────────────────────────
export function useOrderResponses(orderId: string | null, enabled = true) {
    return useQuery({
        queryKey: responseKeys.forOrder(orderId!),
        queryFn: () => responsesApi.listForOrder(orderId!),
        enabled: !!orderId && enabled,
        staleTime: 15_000,
    });
}

export function useSelectResponse(orderId: string) {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: (responseId: string) => responsesApi.select(orderId, responseId),
        onSuccess: (order) => {
            const cached = queryClient.getQueryData<unknown[]>(responseKeys.forOrder(orderId));
            track({ name: 'response_select', responses_count: Array.isArray(cached) ? cached.length : order.responsesCount ?? 0 });
            queryClient.setQueryData(orderKeys.detail(orderId), order);
            queryClient.invalidateQueries({ queryKey: orderKeys.detail(orderId) });
            queryClient.invalidateQueries({ queryKey: orderKeys.lists() });
            queryClient.invalidateQueries({ queryKey: responseKeys.forOrder(orderId) });
            queryClient.invalidateQueries({ queryKey: contractKeys.byOrder(orderId) });
        },
        // Отклик мог быть отозван или устареть: после ошибки перечитываем список
        onError: () => {
            queryClient.invalidateQueries({ queryKey: responseKeys.forOrder(orderId) });
            queryClient.invalidateQueries({ queryKey: orderKeys.detail(orderId) });
        },
    });
}

export function useRejectResponse(orderId: string) {
    const queryClient = useQueryClient();
    return useMutation({
        mutationFn: ({ responseId, reason }: { responseId: string; reason?: string }) =>
            responsesApi.reject(orderId, responseId, reason),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: responseKeys.forOrder(orderId) });
            queryClient.invalidateQueries({ queryKey: orderKeys.detail(orderId) });
        },
    });
}
