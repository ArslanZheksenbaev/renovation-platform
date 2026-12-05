'use client';

import { useQuery } from '@tanstack/react-query';
import { authApi } from '@/api/auth.api';

export const authProviderKeys = {
    all: ['auth', 'providers'] as const,
};

export function useAuthProviders() {
    return useQuery({
        queryKey: authProviderKeys.all,
        queryFn: authApi.providers,
        staleTime: 60 * 60_000,
        retry: false,
    });
}
