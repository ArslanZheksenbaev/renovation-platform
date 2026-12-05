'use client';

import { track } from '@/lib/analytics/analytics';
import { useQuery, useMutation, useQueryClient, useInfiniteQuery } from '@tanstack/react-query';
import { ordersApi } from '@/api/orders.api';
import type { OrdersFilter, CreateOrderRequest } from '@/types/order.types';
import { useRouter } from 'next/navigation';

// ─── Query Keys ────────────────────────────────────────────────────────────────
export const orderKeys = {
    all: ['orders'] as const,
    lists: () => [...orderKeys.all, 'list'] as const,
    list: (filter: OrdersFilter) => [...orderKeys.lists(), filter] as const,
    details: () => [...orderKeys.all, 'detail'] as const,
    detail: (id: string) => [...orderKeys.details(), id] as const,
};

// ─── Queries ───────────────────────────────────────────────────────────────────
export function useOrders(filter: OrdersFilter = {}) {
    return useQuery({
        queryKey: orderKeys.list(filter),
        queryFn: () => ordersApi.getAll(filter),
        staleTime: 30_000,
    });
}

export function useOrder(id: string | null) {
    return useQuery({
        queryKey: orderKeys.detail(id!),
        queryFn: () => ordersApi.getById(id!),
        enabled: !!id,
        staleTime: 30_000,
    });
}

// ─── Mutations ─────────────────────────────────────────────────────────────────
export function useCreateOrder() {
    const queryClient = useQueryClient();
    const router = useRouter();

    return useMutation({
        mutationFn: (data: CreateOrderRequest) => ordersApi.create(data),
        onSuccess: (order) => {
            queryClient.invalidateQueries({ queryKey: orderKeys.lists() });
            router.push(`/orders/${order.id}`);
        },
    });
}

export function useAcceptOrder() {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: ({ orderId, milestonesRevision }: { orderId: string; milestonesRevision: number }) =>
            ordersApi.accept(orderId, milestonesRevision),
        onSuccess: (order) => {
            queryClient.setQueryData(orderKeys.detail(order.id), order);
            queryClient.invalidateQueries({ queryKey: orderKeys.lists() });
            queryClient.invalidateQueries({ queryKey: ['split-proposals', order.id] });
        },
    });
}

export function useRejectOrder() {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: ({ orderId, reason }: { orderId: string; reason?: string }) =>
            ordersApi.reject(orderId, reason),
        onSuccess: (_order, { orderId }) => {
            queryClient.invalidateQueries({ queryKey: orderKeys.detail(orderId) });
            queryClient.invalidateQueries({ queryKey: orderKeys.lists() });
        },
    });
}

export function useCancelOrder() {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: ({ orderId, reason }: { orderId: string; reason?: string }) =>
            ordersApi.cancel(orderId, reason),
        onSuccess: (_order, { orderId }) => {
            queryClient.invalidateQueries({ queryKey: orderKeys.detail(orderId) });
            queryClient.invalidateQueries({ queryKey: orderKeys.lists() });
        },
    });
}

export function useAssignBrigade() {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: ({ orderId, brigadeUserId }: { orderId: string; brigadeUserId: string }) =>
            ordersApi.assignBrigade(orderId, brigadeUserId),
        onSuccess: (order) => {
            queryClient.setQueryData(orderKeys.detail(order.id), order);
            queryClient.invalidateQueries({ queryKey: orderKeys.lists() });
            track({ name: 'order_assign' });
        },
    });
}

export function usePublishOrder() {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: (orderId: string) => ordersApi.publish(orderId),
        onSuccess: (order) => {
            queryClient.setQueryData(orderKeys.detail(order.id), order);
            queryClient.invalidateQueries({ queryKey: orderKeys.lists() });
            track({ name: 'order_publish', specializations_count: order.specializations?.length ?? 0 });
        },
    });
}

export function useUnpublishOrder() {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: (orderId: string) => ordersApi.unpublish(orderId),
        onSuccess: (order) => {
            queryClient.setQueryData(orderKeys.detail(order.id), order);
            queryClient.invalidateQueries({ queryKey: orderKeys.lists() });
            queryClient.invalidateQueries({ queryKey: ['responses'] });
        },
    });
}
