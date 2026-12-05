'use client';

import { track } from '@/lib/analytics/analytics';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { milestonesApi } from '@/api/milestones.api';
import { orderKeys } from './useOrders';

// ─── Query Keys ────────────────────────────────────────────────────────────────
export const milestoneKeys = {
    all: ['milestones'] as const,
    byOrder: (orderId: string) => [...milestoneKeys.all, 'order', orderId] as const,
    detail: (orderId: string, milestoneId: string) =>
        [...milestoneKeys.all, 'detail', orderId, milestoneId] as const,
};

// ─── Queries ───────────────────────────────────────────────────────────────────
export function useMilestones(orderId: string | null) {
    return useQuery({
        queryKey: milestoneKeys.byOrder(orderId!),
        queryFn: () => milestonesApi.getByOrder(orderId!),
        enabled: !!orderId,
        staleTime: 30_000,
    });
}

export function useMilestone(orderId: string | null, milestoneId: string | null) {
    return useQuery({
        queryKey: milestoneKeys.detail(orderId!, milestoneId!),
        queryFn: () => milestonesApi.getById(orderId!, milestoneId!),
        enabled: !!orderId && !!milestoneId,
        staleTime: 30_000,
    });
}

// ─── Mutations ─────────────────────────────────────────────────────────────────
export function useSubmitMilestone(orderId: string) {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: async ({
            milestoneId,
            photos,
            notes,
        }: {
            milestoneId: string;
            photos: File[];
            notes?: string;
        }) => {
            if (photos.length > 0) {
                await milestonesApi.uploadMedia(orderId, milestoneId, photos);
            }
            return milestonesApi.submit(orderId, milestoneId);
        },
        onSuccess: (_milestone, { photos }) => {
            track({ name: 'milestone_submit', photos_count: photos.length });
            queryClient.invalidateQueries({ queryKey: milestoneKeys.byOrder(orderId) });
            queryClient.invalidateQueries({ queryKey: orderKeys.detail(orderId) });
        },
    });
}

export function useConfirmMilestone(orderId: string) {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: (milestoneId: string) => milestonesApi.confirm(orderId, milestoneId),
        // Optimistic update
        onMutate: async (milestoneId) => {
            await queryClient.cancelQueries({ queryKey: milestoneKeys.byOrder(orderId) });
            const prev = queryClient.getQueryData(milestoneKeys.byOrder(orderId));
            return { prev };
        },
        onSuccess: () => {
            track({ name: 'milestone_accept' });
            queryClient.invalidateQueries({ queryKey: milestoneKeys.byOrder(orderId) });
            queryClient.invalidateQueries({ queryKey: orderKeys.detail(orderId) });
        },
        onError: (_err, _vars, context) => {
            if (context?.prev) {
                queryClient.setQueryData(milestoneKeys.byOrder(orderId), context.prev);
            }
        },
    });
}

export function useOpenDispute(orderId: string) {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: ({
            milestoneId,
            description,
        }: {
            milestoneId: string;
            description: string;
        }) => milestonesApi.openDispute(orderId, milestoneId, { description }),
        onSuccess: () => {
            track({ name: 'dispute_open', type: 'MILESTONE' });
            queryClient.invalidateQueries({ queryKey: milestoneKeys.byOrder(orderId) });
            queryClient.invalidateQueries({ queryKey: orderKeys.detail(orderId) });
        },
    });
}
