export type Specialization =
    | 'GENERAL'
    | 'ELECTRICAL'
    | 'PLUMBING'
    | 'TILING'
    | 'PAINTING'
    | 'ROOFING'
    | 'FOUNDATION'
    | 'FINISHING';

export const SPECIALIZATION_LABELS: Record<Specialization, string> = {
    GENERAL: 'Общестроительные',
    ELECTRICAL: 'Электромонтаж',
    PLUMBING: 'Сантехника',
    TILING: 'Укладка плитки',
    PAINTING: 'Покраска',
    ROOFING: 'Кровля',
    FOUNDATION: 'Фундамент',
    FINISHING: 'Чистовая отделка',
};

export interface BrigadeProfile {
    id: string;
    userId: string;
    description?: string;
    experienceYears?: number;
    specializations: Specialization[];
    portfolioUrls: string[];
    verificationDocUrls: string[];
    /** Сколько документов загружено на верификацию (сами ссылки видит только админ) */
    verificationDocsCount: number;
    isVerified: boolean;
    verifiedAt?: string;
    rating: number;
    totalOrders: number;
    totalEarned: number;
    user: {
        id: string;
        fullName: string;
        email: string;
        phone: string;
        city?: string;
        avatarUrl?: string;
    };
    createdAt: string;
    updatedAt: string;
}

export interface Review {
    id: string;
    orderId: string;
    reviewerId: string;
    revieweeId: string;
    rating: number; // 1-5
    comment?: string;
    reviewer: {
        fullName: string;
        avatarUrl?: string;
    };
    createdAt: string;
}

export interface BrigadesFilter {
    city?: string;
    specialization?: Specialization;
    verified?: boolean;
    page?: number;
    size?: number;
}

export interface UpdateBrigadeProfileRequest {
    description?: string;
    experienceYears?: number;
    specializations?: Specialization[];
    /** Ссылки на фото работ */
    portfolioUrls?: string[];
}

export interface CreateReviewRequest {
    rating: number;
    comment?: string;
}
