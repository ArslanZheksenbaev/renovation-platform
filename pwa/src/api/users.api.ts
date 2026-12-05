import apiClient, { ApiResponse } from '@/lib/api';
import type { User } from '@/types/auth';

export interface UpdateUserRequest {
    fullName?: string;
    city?: string;
    /** ИИН, 12 цифр — нужен для договора */
    iin?: string;
}

export const usersApi = {
    /** Получить данные текущего пользователя */
    getMe: async () => {
        const res = await apiClient.get<ApiResponse<User>>('/users/me');
        return res.data.data;
    },

    /** Обновить профиль */
    updateMe: async (data: UpdateUserRequest) => {
        const res = await apiClient.put<ApiResponse<User>>('/users/me', data);
        return res.data.data;
    },

    /** Загрузить аватар */
    uploadAvatar: async (file: File) => {
        const formData = new FormData();
        formData.append('file', file);
        const res = await apiClient.post<ApiResponse<{ avatarUrl: string }>>(
            '/users/me/avatar',
            formData,
            { headers: { 'Content-Type': 'multipart/form-data' } },
        );
        return res.data.data;
    },
};
