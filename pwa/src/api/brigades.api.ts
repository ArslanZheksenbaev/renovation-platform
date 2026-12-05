import apiClient, { ApiResponse } from '@/lib/api';
import type { BrigadeProfile, BrigadesFilter, Review, UpdateBrigadeProfileRequest } from '@/types/brigade.types';
import type { PageResponse } from '@/types/order.types';

/** Бэкенд отдаёт данные бригады плоско (fullName, city, avatarUrl); фронт работает с вложенным user */
type RawBrigade = Partial<BrigadeProfile> & {
    id: string;
    userId: string;
    fullName?: string;
    email?: string;
    phone?: string;
    city?: string;
    avatarUrl?: string;
};

type RawReview = Partial<Review> & { id: string; reviewerName?: string };

export function normalizeBrigade(b: RawBrigade): BrigadeProfile {
    return {
        ...b,
        description: b.description ?? undefined,
        experienceYears: b.experienceYears ?? undefined,
        specializations: b.specializations ?? [],
        portfolioUrls: b.portfolioUrls ?? [],
        verificationDocUrls: b.verificationDocUrls ?? [],
        verificationDocsCount: b.verificationDocsCount ?? b.verificationDocUrls?.length ?? 0,
        isVerified: !!b.isVerified,
        rating: Number(b.rating ?? 0),
        totalOrders: b.totalOrders ?? 0,
        totalEarned: b.totalEarned ?? 0,
        createdAt: b.createdAt ?? '',
        updatedAt: b.updatedAt ?? '',
        user: b.user ?? {
            id: b.userId,
            fullName: b.fullName ?? '',
            email: b.email ?? '',
            phone: b.phone ?? '',
            city: b.city,
            avatarUrl: b.avatarUrl,
        },
    } as BrigadeProfile;
}

function normalizeReview(r: RawReview): Review {
    return {
        ...r,
        rating: Number(r.rating ?? 0),
        reviewer: r.reviewer ?? { fullName: r.reviewerName ?? 'Заказчик' },
    } as Review;
}

function normalizePage<T, R>(page: PageResponse<T>, fn: (x: T) => R): PageResponse<R> {
    return { ...page, items: (page.items ?? []).map(fn) };
}

export const brigadesApi = {
    /** Каталог бригад */
    getAll: async (filter: BrigadesFilter = {}) => {
        const params = { page: 0, size: 20, ...filter };
        const res = await apiClient.get<ApiResponse<PageResponse<RawBrigade>>>('/brigades', { params });
        return normalizePage(res.data.data, normalizeBrigade);
    },

    /** Профиль бригады по ID профиля */
    getById: async (id: string) => {
        const res = await apiClient.get<ApiResponse<RawBrigade>>(`/brigades/${id}`);
        return normalizeBrigade(res.data.data);
    },

    /** Профиль бригады по ID пользователя (заказы ссылаются на бригаду по userId) */
    getByUser: async (userId: string) => {
        const res = await apiClient.get<ApiResponse<RawBrigade>>(`/brigades/by-user/${userId}`);
        return normalizeBrigade(res.data.data);
    },

    /** Свой профиль бригады */
    getMine: async () => {
        const res = await apiClient.get<ApiResponse<RawBrigade>>('/brigades/me');
        return normalizeBrigade(res.data.data);
    },

    /** Обновить свой профиль бригады */
    updateMyProfile: async (data: UpdateBrigadeProfileRequest) => {
        const res = await apiClient.put<ApiResponse<RawBrigade>>('/brigades/me', data);
        return normalizeBrigade(res.data.data);
    },

    /** Загрузить документы верификации */
    uploadDocs: async (files: File[]) => {
        const formData = new FormData();
        files.forEach((f) => formData.append('files', f));
        const res = await apiClient.post<ApiResponse<RawBrigade>>('/brigades/me/docs', formData, {
            headers: { 'Content-Type': 'multipart/form-data' },
        });
        return normalizeBrigade(res.data.data);
    },

    /** Верификация бригады (только ADMIN) */
    verify: async (brigadeId: string) => {
        const res = await apiClient.put<ApiResponse<RawBrigade>>(`/brigades/${brigadeId}/verify`);
        return normalizeBrigade(res.data.data);
    },

    /** Отзывы о бригаде */
    getReviews: async (brigadeId: string, page = 0, size = 10) => {
        const res = await apiClient.get<ApiResponse<PageResponse<RawReview>>>(`/brigades/${brigadeId}/reviews`, {
            params: { page, size },
        });
        return normalizePage(res.data.data, normalizeReview);
    },
};
