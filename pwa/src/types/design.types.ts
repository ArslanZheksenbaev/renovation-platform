export type DesignRoomType = 'LIVING' | 'BEDROOM' | 'KITCHEN' | 'BATHROOM' | 'HALLWAY' | 'KIDS';
export type DesignStatus = 'QUEUED' | 'PROCESSING' | 'DONE' | 'FAILED';
export type DesignPlan = 'FREE' | 'PRO';
export type DesignMaterialCategory = 'FLOOR' | 'WALLS' | 'CEILING' | 'BASEBOARD' | 'LIGHTING';
export type DesignMaterialSource = 'STYLE' | 'PROMPT';
export type DesignErrorCode =
    | 'PROMPT_REJECTED'
    | 'CONTENT_REJECTED'
    | 'LLM_UNAVAILABLE'
    | 'PROVIDER_UNAVAILABLE'
    | 'TIMEOUT'
    | 'INTERNAL';

export interface DesignStyleMaterial {
    category: DesignMaterialCategory;
    categoryName: string;
    code: string;
    name: string;
}

export interface DesignStyle {
    code: string;
    name: string;
    description: string;
    previewImage: string | null;
    materials: DesignStyleMaterial[];
}

export interface DesignQuota {
    plan: DesignPlan;
    limit: number;
    used: number;
    remaining: number;
    periodEndsAt: string | null;
    subscriptionEndsAt: string | null;
    activeGenerations: number;
    maxActiveGenerations: number;
}

export interface DesignGenerationMaterial extends DesignStyleMaterial {
    unit: string;
    source: DesignMaterialSource;
}

export interface DesignGeneration {
    id: string;
    status: DesignStatus;
    plan: DesignPlan;
    style: { code: string; name: string };
    roomType: DesignRoomType;
    prompt: string | null;
    room: { lengthM: number; widthM: number; heightM: number };
    sourceUrl: string | null;
    resultUrl: string | null;
    materials: DesignGenerationMaterial[];
    notInCatalog: string[];
    errorCode: DesignErrorCode | null;
    errorMessage: string | null;
    createdAt: string;
    finishedAt: string | null;
}

export interface DesignGenerationListItem {
    id: string;
    status: DesignStatus;
    styleName: string;
    roomType: DesignRoomType;
    thumbnailUrl: string | null;
    createdAt: string;
}

export interface DesignListPage {
    items: DesignGenerationListItem[];
    total: number;
    page: number;
    size: number;
}

export interface CreateDesignInput {
    photo?: File | null;
    sourceGenerationId?: string | null;
    roomType: DesignRoomType;
    styleCode: string;
    lengthM: number;
    widthM: number;
    heightM: number;
    prompt?: string;
    /** Ключ идемпотентности: один на попытку отправки формы */
    idempotencyKey?: string;
}

export interface DesignSubscription {
    id: string;
    userId: string;
    email: string;
    plan: DesignPlan;
    startsAt: string;
    endsAt: string;
    source: string;
    comment?: string;
    revokedAt?: string;
    active: boolean;
    createdAt: string;
}

export const ROOM_TYPE_LABELS: Record<DesignRoomType, string> = {
    LIVING: 'Гостиная',
    BEDROOM: 'Спальня',
    KITCHEN: 'Кухня',
    BATHROOM: 'Санузел',
    HALLWAY: 'Прихожая',
    KIDS: 'Детская',
};

export const MATERIAL_CATEGORY_LABELS: Record<DesignMaterialCategory, string> = {
    FLOOR: 'Пол',
    WALLS: 'Стены',
    CEILING: 'Потолок',
    BASEBOARD: 'Плинтус',
    LIGHTING: 'Освещение',
};

export const MATERIAL_UNIT_LABELS: Record<string, string> = {
    M2: 'м²',
    M: 'пог. м',
    PCS: 'шт',
};

export const DESIGN_ERROR_TEXTS: Record<DesignErrorCode, string> = {
    PROMPT_REJECTED: 'Пожелания не подошли: опишите, как изменить интерьер комнаты',
    CONTENT_REJECTED: 'Сервис генерации отклонил фото или пожелания. Попробуйте другое фото',
    LLM_UNAVAILABLE: 'Не удалось обработать пожелания. Попробуйте ещё раз чуть позже',
    PROVIDER_UNAVAILABLE: 'Сервис генерации временно недоступен. Попробуйте ещё раз чуть позже',
    TIMEOUT: 'Генерация заняла слишком много времени',
    INTERNAL: 'Что-то пошло не так на нашей стороне',
};

export const DESIGN_LIMITS = {
    maxPhotoBytes: 15 * 1024 * 1024,
    photoTypes: ['image/jpeg', 'image/png', 'image/webp'],
    maxPrompt: 500,
    length: { min: 1, max: 30 },
    width: { min: 1, max: 30 },
    height: { min: 2, max: 6 },
    proPriceKzt: 2990,
    proDays: 30,
    proGenerations: 50,
    freePerMonth: 3,
} as const;
