import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios';
import { useAuthStore } from '@/store/auth';

export const API_BASE_URL = process.env.NEXT_PUBLIC_API_URL || 'http://localhost:8081/api/v1';

export interface ApiResponse<T> {
    data: T;
    message: string;
    success: boolean;
}

const apiClient = axios.create({
    baseURL: API_BASE_URL,
    timeout: 30_000,
    headers: {
        'Content-Type': 'application/json',
    },
});

// Request interceptor
apiClient.interceptors.request.use(
    (config: InternalAxiosRequestConfig) => {
        if (typeof window !== 'undefined') {
            const token = localStorage.getItem('access_token');
            if (token) {
                config.headers.Authorization = `Bearer ${token}`;
            }
        }

        // --- Idempotency Key Injection ---
        const method = config.method?.toLowerCase();
        if (method === 'post' || method === 'put' || method === 'patch') {
            if (!config.headers['Idempotency-Key']) {
                config.headers['Idempotency-Key'] = crypto.randomUUID();
            }
        }
        // ---------------------------------

        return config;
    },
    (error) => Promise.reject(error),
);

// Response interceptor
let isRefreshing = false;
let failedQueue: { resolve: (v: string) => void; reject: (e: unknown) => void }[] = [];

const processQueue = (error: unknown, token: string | null = null) => {
    failedQueue.forEach((prom) => {
        if (error) {
            prom.reject(error);
        } else {
            prom.resolve(token!);
        }
    });
    failedQueue = [];
};

apiClient.interceptors.response.use(
    (response) => response,
    async (error: AxiosError) => {
        const originalRequest = error.config as InternalAxiosRequestConfig & { _retry?: boolean };

        if (error.response?.status === 401 && !originalRequest._retry) {
            if (
                originalRequest.url?.includes('/auth/refresh') ||
                originalRequest.url?.includes('/auth/login') ||
                originalRequest.url?.includes('/auth/register') ||
                // Только гостевые запросы входа: /auth/google/status и /link должны обновлять токен как обычно
                /\/auth\/google(\/complete)?$/.test(originalRequest.url ?? '')
            ) {
                if (typeof window !== 'undefined' && originalRequest.url?.includes('/auth/refresh')) {
                    localStorage.removeItem('access_token');
                    localStorage.removeItem('refresh_token');
                }
                return Promise.reject(error);
            }

            if (isRefreshing) {
                return new Promise((resolve, reject) => {
                    failedQueue.push({ resolve, reject });
                }).then((token) => {
                    originalRequest.headers.Authorization = `Bearer ${token}`;
                    return apiClient(originalRequest);
                });
            }

            originalRequest._retry = true;
            isRefreshing = true;

            try {
                const refreshToken = localStorage.getItem('refresh_token');
                if (!refreshToken) throw new Error('No refresh token');

                const { data } = await apiClient.post<{ data: { accessToken: string; refreshToken: string } }>(
                    '/auth/refresh',
                    { refreshToken },
                );
                const newAccessToken = data.data.accessToken;
                localStorage.setItem('access_token', newAccessToken);
                // Бэкенд ротирует refresh-токен: старый уже отозван, сохраняем новый
                if (data.data.refreshToken) localStorage.setItem('refresh_token', data.data.refreshToken);

                processQueue(null, newAccessToken);
                originalRequest.headers.Authorization = `Bearer ${newAccessToken}`;
                return apiClient(originalRequest);
            } catch (refreshError) {
                processQueue(refreshError, null);
                // Сессия окончательно протухла: сбрасываем стор и cookie, отправляем на вход
                useAuthStore.getState().logout();
                if (typeof window !== 'undefined' && !window.location.pathname.startsWith('/login')) {
                    const from = window.location.pathname + window.location.search;
                    window.location.assign(`/login?from=${encodeURIComponent(from)}`);
                }
                return Promise.reject(refreshError);
            } finally {
                isRefreshing = false;
            }
        }

        return Promise.reject(error);
    },
);

export default apiClient;
