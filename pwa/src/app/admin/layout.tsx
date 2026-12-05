'use client';

import React, { useEffect } from 'react';
import { useRouter } from 'next/navigation';
import { PageLoader } from '@/components/ui';
import { useAuthStore } from '@/store/auth';

/** Раздел администратора: навигация в шапке приложения, здесь — только проверка роли */
export default function AdminLayout({ children }: { children: React.ReactNode }) {
    const router = useRouter();
    const { user, isLoading } = useAuthStore();

    useEffect(() => {
        if (!isLoading && user && user.role !== 'ADMIN') router.replace('/');
    }, [user, isLoading, router]);

    if (!user || user.role !== 'ADMIN') return <PageLoader />;
    return <>{children}</>;
}
