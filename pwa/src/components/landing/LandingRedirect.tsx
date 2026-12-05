'use client';

import React, { useEffect } from 'react';
import { useRouter } from 'next/navigation';
import { PageLoader } from '@/components/ui';
import { useAuthStore } from '@/store/auth';

/** Авторизованным лендинг не нужен: сразу в рабочий раздел (админ — в /admin). Гостям отдаёт children. */
export function LandingRedirect({ children }: { children: React.ReactNode }) {
    const router = useRouter();
    const { user, isAuthenticated, isLoading } = useAuthStore();

    useEffect(() => {
        if (!isLoading && isAuthenticated) {
            router.replace(user?.role === 'ADMIN' ? '/admin' : '/orders');
        }
    }, [isAuthenticated, isLoading, router, user]);

    if (isAuthenticated) return <PageLoader />;
    return <>{children}</>;
}
