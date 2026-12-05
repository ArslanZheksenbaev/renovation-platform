'use client';

import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { designApi } from '@/api/design.api';
import type { CreateDesignInput, DesignGeneration } from '@/types/design.types';

export const designKeys = {
    all: ['design'] as const,
    styles: () => [...designKeys.all, 'styles'] as const,
    quota: () => [...designKeys.all, 'quota'] as const,
    history: () => [...designKeys.all, 'history'] as const,
    generation: (id: string) => [...designKeys.all, 'generation', id] as const,
    adminSubs: (email: string) => [...designKeys.all, 'admin-subs', email] as const,
};

export function useDesignStyles() {
    return useQuery({ queryKey: designKeys.styles(), queryFn: designApi.styles, staleTime: 60 * 60_000 });
}

export function useDesignQuota() {
    return useQuery({ queryKey: designKeys.quota(), queryFn: designApi.quota, staleTime: 15_000 });
}

export function useDesignHistory() {
    return useInfiniteQuery({
        queryKey: designKeys.history(),
        queryFn: ({ pageParam }) => designApi.list(pageParam, 20),
        initialPageParam: 0,
        getNextPageParam: (last) => {
            const items = last.items ?? [];
            return items.length >= last.size && (last.page + 1) * last.size < last.total ? last.page + 1 : undefined;
        },
        staleTime: 15_000,
    });
}

const isActive = (g?: DesignGeneration) => g?.status === 'QUEUED' || g?.status === 'PROCESSING';

/** Polling раз в 3 с, пока генерация в работе; в фоновой вкладке не опрашиваем */
export function useDesignGeneration(id: string | null) {
    return useQuery({
        queryKey: designKeys.generation(id ?? ''),
        queryFn: () => designApi.get(id!),
        enabled: !!id,
        retry: false,
        refetchInterval: (q) => (isActive(q.state.data) ? 3000 : false),
        refetchIntervalInBackground: false,
    });
}

export function useCreateDesign() {
    const qc = useQueryClient();
    return useMutation({
        mutationFn: (input: CreateDesignInput) => designApi.create(input),
        onSuccess: (g) => {
            qc.setQueryData(designKeys.generation(g.id), g);
        },
        onSettled: () => {
            qc.invalidateQueries({ queryKey: designKeys.quota() });
            qc.invalidateQueries({ queryKey: designKeys.history() });
        },
    });
}

export function useDeleteDesign() {
    const qc = useQueryClient();
    return useMutation({
        mutationFn: (id: string) => designApi.remove(id),
        onSuccess: (_d, id) => {
            qc.removeQueries({ queryKey: designKeys.generation(id) });
            qc.invalidateQueries({ queryKey: designKeys.quota() });
            qc.invalidateQueries({ queryKey: designKeys.history() });
        },
    });
}

export function useAdminSubscriptions(email: string) {
    return useQuery({
        queryKey: designKeys.adminSubs(email),
        queryFn: () => designApi.adminSubscriptions(email),
        enabled: !!email,
        retry: false,
    });
}

export function useGrantPro() {
    const qc = useQueryClient();
    return useMutation({
        mutationFn: designApi.adminGrant,
        onSuccess: () => qc.invalidateQueries({ queryKey: [...designKeys.all, 'admin-subs'] }),
    });
}

export function useRevokePro() {
    const qc = useQueryClient();
    return useMutation({
        mutationFn: (v: { id: string; comment?: string }) => designApi.adminRevoke(v.id, v.comment),
        onSuccess: () => qc.invalidateQueries({ queryKey: [...designKeys.all, 'admin-subs'] }),
    });
}
