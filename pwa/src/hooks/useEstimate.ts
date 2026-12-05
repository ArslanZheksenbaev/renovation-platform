'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { estimateApi } from '@/api/estimate.api';
import { apiErrorCode } from '@/lib/googleAuth';
import type { Estimate, EstimateParamsInput } from '@/types/estimate.types';

export const estimateKeys = {
    all: ['estimate'] as const,
    options: () => [...estimateKeys.all, 'options'] as const,
    detail: (generationId: string) => [...estimateKeys.all, 'detail', generationId] as const,
    adminItems: (kind: string, q: string) => [...estimateKeys.all, 'admin-items', kind, q] as const,
    adminItemsAll: () => [...estimateKeys.all, 'admin-items'] as const,
    parserPrices: () => [...estimateKeys.all, 'parser-prices'] as const,
    imports: () => [...estimateKeys.all, 'imports'] as const,
    regions: () => [...estimateKeys.all, 'regions'] as const,
};

export function useEstimateOptions() {
    return useQuery({ queryKey: estimateKeys.options(), queryFn: estimateApi.options, staleTime: 10 * 60_000 });
}

/** GET сметы; если её ещё нет (ESTIMATE_404), сразу считаем PUT с пустым телом */
export function useEstimate(generationId: string) {
    return useQuery({
        queryKey: estimateKeys.detail(generationId),
        queryFn: async (): Promise<Estimate> => {
            try {
                return await estimateApi.get(generationId);
            } catch (err) {
                const { code, status } = apiErrorCode(err);
                if (code === 'ESTIMATE_404' || (status === 404 && code !== 'DESIGN_404')) {
                    return estimateApi.calculate(generationId, {});
                }
                throw err;
            }
        },
        enabled: !!generationId,
        retry: false,
        refetchOnWindowFocus: false,
        staleTime: 60_000,
    });
}

export function useRecalculateEstimate(generationId: string) {
    const qc = useQueryClient();
    return useMutation({
        mutationFn: (body: EstimateParamsInput) => estimateApi.calculate(generationId, body),
        onSuccess: (data) => qc.setQueryData(estimateKeys.detail(generationId), data),
        onError: (err) => {
            // конфликт версии: подтягиваем актуальную смету
            if (apiErrorCode(err).code === 'ESTIMATE_003') qc.invalidateQueries({ queryKey: estimateKeys.detail(generationId) });
        },
    });
}

// ─── Админка ─────────────────────────────────────────────
export function useAdminItems(kind: 'MATERIAL' | 'WORK' | '', q: string) {
    return useQuery({
        queryKey: estimateKeys.adminItems(kind, q),
        queryFn: () => estimateApi.adminItems({ kind: kind || undefined, q }),
        staleTime: 15_000,
    });
}

export function useSetManualPrice() {
    const qc = useQueryClient();
    return useMutation({
        mutationFn: ({ code, manualPrice }: { code: string; manualPrice: number | null }) => estimateApi.adminSetManualPrice(code, manualPrice),
        onSuccess: () => qc.invalidateQueries({ queryKey: estimateKeys.adminItemsAll() }),
    });
}

export function useParserPrices() {
    return useQuery({ queryKey: estimateKeys.parserPrices(), queryFn: estimateApi.adminParserPrices, staleTime: 15_000 });
}

export function usePriceImports() {
    return useQuery({ queryKey: estimateKeys.imports(), queryFn: estimateApi.adminImports, staleTime: 15_000 });
}

export function useImportPrices() {
    const qc = useQueryClient();
    return useMutation({
        mutationFn: estimateApi.adminImport,
        onSuccess: (_d, vars) => {
            if (!vars.dryRun) {
                qc.invalidateQueries({ queryKey: estimateKeys.parserPrices() });
                qc.invalidateQueries({ queryKey: estimateKeys.imports() });
                qc.invalidateQueries({ queryKey: estimateKeys.adminItemsAll() });
                qc.invalidateQueries({ queryKey: estimateKeys.options() });
            }
        },
    });
}

export function useRegions() {
    return useQuery({ queryKey: estimateKeys.regions(), queryFn: estimateApi.adminRegions, staleTime: 15_000 });
}

export function useSetRegion() {
    const qc = useQueryClient();
    return useMutation({
        mutationFn: ({ city, ...data }: { city: string; materialsCoef: number; worksCoef: number }) => estimateApi.adminSetRegion(city, data),
        onSuccess: () => qc.invalidateQueries({ queryKey: estimateKeys.regions() }),
    });
}
