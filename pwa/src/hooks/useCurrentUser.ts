'use client';

import { useQuery } from '@tanstack/react-query';
import { usersApi } from '@/api/users.api';
import { useAuthStore } from '@/store/auth';

export const userKeys = {
    me: ['users', 'me'] as const,
};

export function useCurrentUser() {
    const isAuthenticated = useAuthStore((s) => s.isAuthenticated);

    return useQuery({
        queryKey: userKeys.me,
        queryFn: usersApi.getMe,
        enabled: isAuthenticated,
        staleTime: 60_000,
    });
}
