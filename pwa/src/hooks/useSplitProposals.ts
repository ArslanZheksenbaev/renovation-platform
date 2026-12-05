'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { splitApi } from '@/api/split.api';
import { orderKeys } from '@/hooks/useOrders';
import type { CreateSplitProposalRequest } from '@/types/order.types';
import { DEFAULT_SPLIT_POLICY } from '@/utils/splitPolicy';

export const splitKeys = {
    policy: ['split-policy'] as const,
    list: (orderId: string) => ['split-proposals', orderId] as const,
};

export function useSplitPolicy(enabled = true) {
    return useQuery({
        enabled,
        queryKey: splitKeys.policy,
        queryFn: splitApi.getPolicy,
        staleTime: 60 * 60_000,
        placeholderData: DEFAULT_SPLIT_POLICY,
    });
}

export function useSplitProposals(orderId: string | null, enabled = true) {
    return useQuery({
        queryKey: splitKeys.list(orderId!),
        queryFn: () => splitApi.list(orderId!),
        enabled: !!orderId && enabled,
        staleTime: 15_000,
    });
}

function useInvalidate(orderId: string) {
    const queryClient = useQueryClient();
    return () => {
        queryClient.invalidateQueries({ queryKey: splitKeys.list(orderId) });
        queryClient.invalidateQueries({ queryKey: orderKeys.detail(orderId) });
        queryClient.invalidateQueries({ queryKey: orderKeys.lists() });
    };
}

export function useProposeSplit(orderId: string) {
    const invalidate = useInvalidate(orderId);
    return useMutation({
        mutationFn: (data: CreateSplitProposalRequest) => splitApi.propose(orderId, data),
        onSuccess: invalidate,
    });
}

export function useAcceptSplit(orderId: string) {
    const invalidate = useInvalidate(orderId);
    return useMutation({
        mutationFn: (proposalId: string) => splitApi.accept(orderId, proposalId),
        onSuccess: invalidate,
    });
}

export function useRejectSplit(orderId: string) {
    const invalidate = useInvalidate(orderId);
    return useMutation({
        mutationFn: ({ proposalId, reason }: { proposalId: string; reason?: string }) =>
            splitApi.reject(orderId, proposalId, reason),
        onSuccess: invalidate,
    });
}
