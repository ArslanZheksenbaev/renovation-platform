import apiClient, { ApiResponse } from '@/lib/api';
import type {
    AdminEstimateItem,
    Estimate,
    EstimateOptions,
    EstimateParamsInput,
    EstimateRegion,
    ParserPrice,
    PriceImportHistoryItem,
    PriceImportResult,
} from '@/types/estimate.types';

/** Смета по дизайну (ТЗ-10) */
export const estimateApi = {
    options: async () => {
        const res = await apiClient.get<ApiResponse<EstimateOptions>>('/design/estimate/options');
        return res.data.data;
    },

    get: async (generationId: string) => {
        const res = await apiClient.get<ApiResponse<Estimate>>(`/design/generations/${generationId}/estimate`);
        return res.data.data;
    },

    calculate: async (generationId: string, input: EstimateParamsInput = {}) => {
        // контракт п. 5.3: { params: {...}, version }
        const { version, ...params } = input;
        const res = await apiClient.put<ApiResponse<Estimate>>(`/design/generations/${generationId}/estimate`, { params, version });
        return res.data.data;
    },

    // ─── Админ ────────────────────────────────────────────────
    adminItems: async (params: { kind?: 'MATERIAL' | 'WORK'; q?: string }) => {
        const res = await apiClient.get<ApiResponse<AdminEstimateItem[]>>('/admin/estimate/items', {
            params: { kind: params.kind || undefined, q: params.q || undefined },
        });
        return res.data.data;
    },

    adminSetManualPrice: async (code: string, manualPrice: number | null) => {
        const res = await apiClient.patch<ApiResponse<AdminEstimateItem>>(`/admin/estimate/items/${encodeURIComponent(code)}`, { manualPrice });
        return res.data.data;
    },

    adminParserPrices: async () => {
        const res = await apiClient.get<ApiResponse<ParserPrice[]>>('/admin/estimate/parser-prices');
        return res.data.data;
    },

    adminImports: async () => {
        const res = await apiClient.get<ApiResponse<PriceImportHistoryItem[]>>('/admin/estimate/price-imports');
        return res.data.data;
    },

    adminImport: async (input: { summary: File; meta?: File | null; dryRun: boolean }) => {
        const fd = new FormData();
        fd.append('summary', input.summary);
        if (input.meta) fd.append('meta', input.meta);
        fd.append('dryRun', String(input.dryRun));
        const res = await apiClient.post<ApiResponse<PriceImportResult>>('/admin/estimate/price-imports', fd, {
            headers: { 'Content-Type': 'multipart/form-data' },
        });
        return res.data.data;
    },

    adminRegions: async () => {
        const res = await apiClient.get<ApiResponse<EstimateRegion[]>>('/admin/estimate/regions');
        return res.data.data;
    },

    adminSetRegion: async (city: string, data: { materialsCoef: number; worksCoef: number }) => {
        const res = await apiClient.put<ApiResponse<EstimateRegion>>(`/admin/estimate/regions/${encodeURIComponent(city)}`, data);
        return res.data.data;
    },
};
