'use client';

import React, { Suspense, useEffect, useState } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { AuthLayout, authStyles as s } from '@/components/auth/AuthLayout';
import { Button } from '@/components/Button';
import { Banner, Input, PageLoader } from '@/components/ui';
import { useAuthProviders } from '@/hooks/useAuthProviders';

/** Dev-заглушка Google (только при providers.google.mode = stub): имитирует экран выбора аккаунта */
function StubForm() {
    const router = useRouter();
    const params = useSearchParams();
    const { data: providers, isLoading, isError } = useAuthProviders();
    const [email, setEmail] = useState('');
    const [name, setName] = useState('');
    const state = params.get('state') ?? '';
    const unavailable = !isLoading && (isError || providers?.google.mode !== 'stub');

    useEffect(() => {
        if (unavailable) router.replace('/login');
    }, [unavailable, router]);

    if (isLoading || unavailable) return <PageLoader />;

    const submit = (e: React.FormEvent) => {
        e.preventDefault();
        const code = encodeURIComponent(`stub:${email.trim()}:${name.trim()}`);
        window.location.assign(`/auth/google/callback?code=${code}&state=${encodeURIComponent(state)}`);
    };

    return (
        <>
            <div className={s.head}>
                <div>
                    <h1 className={s.title}>Google (заглушка)</h1>
                    <p className={s.subtitle}>Только для разработки: вместо экрана Google</p>
                </div>
            </div>
            <Banner tone="warning">Это тестовый режим. Настоящий Google не используется.</Banner>
            <form className={s.form} onSubmit={submit}>
                <Input label="Email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoFocus />
                <Input label="Имя" value={name} onChange={(e) => setName(e.target.value)} required />
                <Button type="submit" fullWidth size="lg">Продолжить</Button>
            </form>
        </>
    );
}

export default function GoogleStubPage() {
    return (
        <AuthLayout>
            <Suspense>
                <StubForm />
            </Suspense>
        </AuthLayout>
    );
}
