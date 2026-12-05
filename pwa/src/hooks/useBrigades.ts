'use client';

import { useQuery } from '@tanstack/react-query';
import { brigadesApi } from '@/api/brigades.api';
import type { BrigadesFilter } from '@/types/brigade.types';

export const brigadeKeys = {
    all: ['brigades'] as const,
    lists: () => [...brigadeKeys.all, 'list'] as const,
    list: (filter: BrigadesFilter) => [...brigadeKeys.lists(), filter] as const,
    details: () => [...brigadeKeys.all, 'detail'] as const,
    detail: (id: string) => [...brigadeKeys.details(), id] as const,
    reviews: (id: string) => [...brigadeKeys.detail(id), 'reviews'] as const,
};

export function useBrigades(filter: BrigadesFilter = {}, enabled = true) {
    return useQuery({
        enabled,
        queryKey: brigadeKeys.list(filter),
        queryFn: () => brigadesApi.getAll(filter),
        staleTime: 60_000,
    });
}

export function useBrigade(id: string | null) {
    return useQuery({
        queryKey: brigadeKeys.detail(id!),
        queryFn: () => brigadesApi.getById(id!),
        enabled: !!id,
        staleTime: 60_000,
    });
}

export function useBrigadeReviews(brigadeId: string | null, page = 0, size = 10) {
    return useQuery({
        queryKey: [...brigadeKeys.reviews(brigadeId!), page],
        queryFn: () => brigadesApi.getReviews(brigadeId!, page, size),
        enabled: !!brigadeId,
        staleTime: 60_000,
    });
}

/** Свой профиль бригады (редактор анкеты) */
export function useMyBrigade(enabled = true) {
    return useQuery({
        queryKey: [...brigadeKeys.all, 'me'],
        queryFn: () => brigadesApi.getMine(),
        enabled,
        staleTime: 30_000,
    });
}

/** Профиль бригады по userId (из заказа) */
export function useBrigadeByUser(userId: string | null | undefined) {
    return useQuery({
        queryKey: [...brigadeKeys.all, 'by-user', userId],
        queryFn: () => brigadesApi.getByUser(userId!),
        enabled: !!userId,
        staleTime: 60_000,
    });
}
