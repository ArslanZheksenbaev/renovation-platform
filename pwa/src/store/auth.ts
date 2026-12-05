import { create } from 'zustand';
import type { User, AuthTokens } from '../types/auth';

interface AuthState {
    user: User | null;
    isAuthenticated: boolean;
    isLoading: boolean;
    // Actions
    login: (user: User, tokens: AuthTokens) => void;
    logout: () => void;
    updateProfile: (user: Partial<User>) => void;
    restoreSession: () => void;
}

const ACCESS_TOKEN_KEY = 'access_token';
const REFRESH_TOKEN_KEY = 'refresh_token';
const USER_PROFILE_KEY = 'user_profile';

/** Записывает/удаляет куки (не httpOnly, видна JS — нужна только для middleware).
 *  В Phase 6 мигрируем на httpOnly через API route. */
function setCookie(name: string, value: string, days = 30) {
    if (typeof document === 'undefined') return;
    const expires = new Date(Date.now() + days * 86_400_000).toUTCString();
    document.cookie = `${name}=${encodeURIComponent(value)}; expires=${expires}; path=/; SameSite=Lax`;
}

function deleteCookie(name: string) {
    if (typeof document === 'undefined') return;
    document.cookie = `${name}=; expires=Thu, 01 Jan 1970 00:00:00 UTC; path=/;`;
}

export const useAuthStore = create<AuthState>((set, get) => ({
    user: null,
    isAuthenticated: false,
    isLoading: true,

    login: (user, tokens) => {
        if (typeof window !== 'undefined' && tokens) {
            if (tokens.accessToken) localStorage.setItem(ACCESS_TOKEN_KEY, tokens.accessToken);
            if (tokens.refreshToken) localStorage.setItem(REFRESH_TOKEN_KEY, tokens.refreshToken);
            localStorage.setItem(USER_PROFILE_KEY, JSON.stringify(user));
            // Дублируем в cookie для middleware
            if (tokens.accessToken) setCookie(ACCESS_TOKEN_KEY, tokens.accessToken, 1);
        }
        set({ user, isAuthenticated: !!tokens?.accessToken });
    },

    logout: () => {
        if (typeof window !== 'undefined') {
            localStorage.removeItem(ACCESS_TOKEN_KEY);
            localStorage.removeItem(REFRESH_TOKEN_KEY);
            localStorage.removeItem(USER_PROFILE_KEY);
            deleteCookie(ACCESS_TOKEN_KEY);
        }
        set({ user: null, isAuthenticated: false });
    },

    updateProfile: (updates) => {
        const { user } = get();
        if (!user) return;
        const updated = { ...user, ...updates };
        set({ user: updated });
        if (typeof window !== 'undefined') {
            localStorage.setItem(USER_PROFILE_KEY, JSON.stringify(updated));
        }
    },

    restoreSession: () => {
        if (typeof window === 'undefined') return;

        try {
            const accessToken = localStorage.getItem(ACCESS_TOKEN_KEY);
            const profileStr = localStorage.getItem(USER_PROFILE_KEY);

            if (accessToken && profileStr) {
                const user: User = JSON.parse(profileStr);
                // Синхронизируем cookie (могла протухнуть)
                setCookie(ACCESS_TOKEN_KEY, accessToken, 1);
                set({ user, isAuthenticated: true });
            }
        } catch {
            localStorage.removeItem(ACCESS_TOKEN_KEY);
            localStorage.removeItem(REFRESH_TOKEN_KEY);
            localStorage.removeItem(USER_PROFILE_KEY);
            deleteCookie(ACCESS_TOKEN_KEY);
        } finally {
            set({ isLoading: false });
        }
    },
}));

