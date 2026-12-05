import apiClient, { ApiResponse } from '@/lib/api';
import type {
    LoginRequest, RegisterRequest, LoginResponse, User, AuthTokens,
    AuthProviders, GoogleCodeRequest, GoogleAuthResult, GoogleCompleteRequest, GoogleStatus,
} from '@/types/auth';

/**
 * Нормализует ответ от бэкенда, поддерживая разные форматы именования (snake_case/camelCase)
 * и разную вложенность (прямо в корне или в объекте tokens).
 */
function normalizeAuthResponse(data: any): LoginResponse {
    // 1. Ищем пользователя
    const user = data.user || data;

    // 2. Ищем токены
    const rawTokens = data.tokens || data;

    const tokens: AuthTokens = {
        accessToken: rawTokens.accessToken || rawTokens.access_token,
        refreshToken: rawTokens.refreshToken || rawTokens.refresh_token,
        expiresIn: rawTokens.expiresIn || rawTokens.expires_in || 3600,
    };

    return { user, tokens };
}

export const authApi = {
    login: async (data: LoginRequest) => {
        const res = await apiClient.post<ApiResponse<any>>('/auth/login', data);
        return normalizeAuthResponse(res.data.data || res.data);
    },

    register: async (data: RegisterRequest) => {
        const res = await apiClient.post<ApiResponse<any>>('/auth/register', data);
        return normalizeAuthResponse(res.data.data || res.data);
    },

    logout: async () => {
        await apiClient.post('/auth/logout');
    },

    refresh: async (refreshToken: string) => {
        const res = await apiClient.post<ApiResponse<any>>('/auth/refresh', {
            refreshToken,
        });
        const d = res.data.data || res.data;
        return {
            accessToken: d.accessToken || d.access_token,
        };
    },

    me: async () => {
        const res = await apiClient.get<ApiResponse<User>>('/users/me');
        return res.data.data || (res.data as any).user || res.data;
    },

    verifyEmail: async (token: string) => {
        const res = await apiClient.post<ApiResponse<any>>('/auth/verify-email', { token });
        return res.data;
    },

    resendVerification: async () => {
        const res = await apiClient.post<ApiResponse<any>>('/auth/resend-verification');
        return res.data;
    },

    providers: async () => {
        const res = await apiClient.get<ApiResponse<AuthProviders>>('/auth/providers');
        return res.data.data;
    },

    googleSignIn: async (data: GoogleCodeRequest) => {
        const res = await apiClient.post<ApiResponse<GoogleAuthResult>>('/auth/google', data);
        return res.data.data;
    },

    googleComplete: async (data: GoogleCompleteRequest) => {
        const res = await apiClient.post<ApiResponse<any>>('/auth/google/complete', data);
        return normalizeAuthResponse(res.data.data || res.data);
    },

    googleStatus: async () => {
        const res = await apiClient.get<ApiResponse<GoogleStatus>>('/auth/google/status');
        return res.data.data;
    },

    googleLink: async (data: GoogleCodeRequest) => {
        const res = await apiClient.post<ApiResponse<GoogleStatus>>('/auth/google/link', data);
        return res.data.data;
    },

    googleUnlink: async () => {
        const res = await apiClient.delete<ApiResponse<GoogleStatus>>('/auth/google/link');
        return res.data.data;
    },
};
