/** Смета по дизайну (ТЗ-10) */
export type EstimateTier = 'ECONOMY' | 'STANDARD' | 'PREMIUM';
export type RoomCondition = 'READY' | 'NEW_BUILDING' | 'SECONDARY';
export type EstimateCategoryCode = 'FLOOR' | 'WALLS' | 'CEILING' | 'BASEBOARD' | 'LIGHTING';
export type EstimateUnit = 'M2' | 'M' | 'PCS' | 'L' | 'KG';
export type PriceSource = 'PARSER' | 'MANUAL' | 'NONE';

export interface EstimateParams {
    tier: EstimateTier;
    city: string;
    roomCondition: RoomCondition;
    doors: number;
    windows: number;
    apronLengthM: number | null;
    excludedCategories: EstimateCategoryCode[];
    includeWorks: boolean;
    includeReserve: boolean;
}

export interface EstimateOptions {
    cities: string[];
    defaultCity: string;
    tiers: { code: EstimateTier; name: string; hint: string }[];
    roomConditions: { code: RoomCondition; name: string }[];
    pricesCollectedAt: string | null;
    priceShops: string[];
    reservePct: number;
    accuracyPct: number;
}

export interface EstimateLine {
    kind: 'MATERIAL' | 'WORK';
    itemCode: string;
    name: string;
    designMaterialCode: string | null;
    prep: boolean;
    fromPrompt: boolean;
    quantity: number;
    unit: EstimateUnit;
    unitPrice: number | null;
    total: number | null;
    priceSource: PriceSource;
    priceInfo: { shops: number; products: number; min: number; max: number } | null;
}

export interface EstimateCategory {
    category: EstimateCategoryCode;
    categoryName: string;
    measure: number | null;
    measureUnit: EstimateUnit | null;
    materialsTotal: number;
    worksTotal: number;
    materialsPerUnit: number | null;
    worksPerUnit: number | null;
    lines: EstimateLine[];
}

export interface Estimate {
    id: string;
    generationId: string;
    version: number;
    calculatedAt: string;
    pricesCollectedAt: string | null;
    pricesOutdated: boolean;
    incomplete: boolean;
    params: EstimateParams;
    room: {
        lengthM: number;
        widthM: number;
        heightM: number;
        floorAreaM2: number;
        wallAreaM2: number;
        ceilingAreaM2: number;
        perimeterM: number;
        baseboardLengthM: number;
    };
    categories: EstimateCategory[];
    notInCatalog: string[];
    totals: { materials: number; works: number; reserve: number; grand: number; rangeFrom: number; rangeTo: number };
}

export type EstimateParamsInput = Partial<EstimateParams> & { version?: number };

// ─── Админка ─────────────────────────────────────────────
export interface AdminEstimateItem {
    code: string;
    kind: 'MATERIAL' | 'WORK';
    nameRu: string;
    unit: EstimateUnit;
    parserCategory: string | null;
    manualPrice: number | null;
    active: boolean;
    effectivePrice: number | null;
    effectiveSource: PriceSource;
    updatedAt: string;
}

export interface ParserPrice {
    category: string;
    median: number;
    min: number;
    max: number;
    nSources: number;
    nProducts: number;
    perSiteMedian: Record<string, number>;
    runId: string;
    collectedAt: string;
    outdated: boolean;
}

export interface PriceImportSnapshot {
    median: number;
    min: number;
    max: number;
    nSources: number;
    nProducts?: number;
}

export type PriceImportStatus = 'APPLIED' | 'SKIPPED_LOW_SOURCES' | 'SKIPPED_OLDER' | 'UNKNOWN_CATEGORY' | 'UNCHANGED';

export interface PriceImportResult {
    runId: string;
    collectedAt: string;
    applied: boolean;
    categories: {
        category: string;
        old: PriceImportSnapshot | null;
        new: PriceImportSnapshot | null;
        changePct: number | null;
        status: PriceImportStatus;
    }[];
    warnings: string[];
}

export interface PriceImportHistoryItem {
    runId: string;
    parserVersion: string | null;
    collectedAt: string;
    importedAt: string;
    importedBy: string | null;
    importedByName: string | null;
}

export interface EstimateRegion {
    city: string;
    materialsCoef: number;
    worksCoef: number;
}
