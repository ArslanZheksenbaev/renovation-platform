import apiClient, { ApiResponse } from '@/lib/api';
import type { Review } from '@/types/brigade.types';
import type { CreateReviewRequest } from '@/types/brigade.types';
import type { PageResponse } from '@/types/order.types';

export const reviewsApi = {
    /** Оставить отзыв по заказу */
    create: async (data: { orderId: string; rating: number; comment?: string }) => {
        const res = await apiClient.post<ApiResponse<Review>>(
            '/reviews',
            data,
        );
        return res.data.data;
    },

    /** Получить отзывы пользователя */
    getByUser: async (userId: string, page = 0, size = 10) => {
        const res = await apiClient.get<ApiResponse<PageResponse<Review>>>(
            `/users/${userId}/reviews`,
            { params: { page, size } },
        );
        return res.data.data;
    },
};
