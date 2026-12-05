'use client';

import { track } from '@/lib/analytics/analytics';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { paymentsApi } from '@/api/payments.api';
import type { PaymentMethod } from '@/types/payment.types';
import { orderKeys } from './useOrders';
import { milestoneKeys } from './useMilestones';

export const paymentKeys = {
    all: ['payments'] as const,
    byOrder: (orderId: string) => [...paymentKeys.all, 'order', orderId] as const,
    my: (page: number) => [...paymentKeys.all, 'my', page] as const,
    requisites: () => [...paymentKeys.all, 'requisites'] as const,
};

export function useOrderPayments(orderId: string | null) {
    return useQuery({
        queryKey: paymentKeys.byOrder(orderId!),
        queryFn: () => paymentsApi.getByOrder(orderId!),
        enabled: !!orderId,
        staleTime: 30_000,
    });
}

export function useMyPayments(page = 0) {
    return useQuery({
        queryKey: paymentKeys.my(page),
        queryFn: () => paymentsApi.getMy(page),
    });
}

export function useMyRequisites(enabled = true) {
    return useQuery({
        queryKey: paymentKeys.requisites(),
        queryFn: () => paymentsApi.getMyRequisites(),
        enabled,
    });
}

/** Все мутации оплаты обновляют оплаты, этапы и сам заказ (он может стать COMPLETED) */
function useInvalidateOrder(orderId: string) {
    const queryClient = useQueryClient();
    return () => {
        queryClient.invalidateQueries({ queryKey: paymentKeys.all });
        queryClient.invalidateQueries({ queryKey: milestoneKeys.byOrder(orderId) });
        queryClient.invalidateQueries({ queryKey: orderKeys.detail(orderId) });
    };
}

export function useMarkPaid(orderId: string) {
    const invalidate = useInvalidateOrder(orderId);
    return useMutation({
        mutationFn: ({
            milestoneId,
            method,
            receipt,
        }: {
            milestoneId: string;
            method: PaymentMethod;
            receipt?: File | null;
        }) => paymentsApi.markPaid(orderId, milestoneId, method, receipt),
        onSuccess: invalidate,
    });
}

export function useConfirmPayment(orderId: string) {
    const invalidate = useInvalidateOrder(orderId);
    return useMutation({
        mutationFn: (milestoneId: string) => paymentsApi.confirm(orderId, milestoneId),
        onSuccess: invalidate,
    });
}

export function useDisputePayment(orderId: string) {
    const invalidate = useInvalidateOrder(orderId);
    return useMutation({
        mutationFn: ({ milestoneId, reason }: { milestoneId: string; reason: string }) =>
            paymentsApi.dispute(orderId, milestoneId, reason),
        onSuccess: () => {
            invalidate();
            track({ name: 'dispute_open', type: 'PAYMENT' });
        },
    });
}
