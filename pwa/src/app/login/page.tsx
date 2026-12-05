'use client';

import React, { Suspense, useState } from 'react';
import Link from 'next/link';
import { useRouter, useSearchParams } from 'next/navigation';
import { AuthLayout, authStyles as s } from '@/components/auth/AuthLayout';
import { Button } from '@/components/Button';
import { Banner, Checkbox, Input, PasswordInput } from '@/components/ui';
import { GoogleButton } from '@/components/auth/GoogleButton';
import { authApi } from '@/api/auth.api';
import { useAuthProviders } from '@/hooks/useAuthProviders';
import { safeFrom } from '@/lib/googleAuth';
import { track } from '@/lib/analytics/analytics';
import { useAuthStore } from '@/store/auth';

function errorText(err: unknown): string {
    const e = err as { response?: { status?: number; data?: { code?: string; message?: string } } };
    const status = e?.response?.status;
    const code = e?.response?.data?.code;
    if (status === 429 || code === 'GENERAL_005') return 'Слишком много попыток входа. Попробуйте через 15 минут.';
    if (code === 'AUTH_007') return 'Аккаунт заблокирован. Напишите в поддержку.';
    if (status === 401 || code === 'AUTH_001') return 'Неверный логин или пароль.';
    if (!e?.response) return 'Нет соединения с сервером. Проверьте интернет и попробуйте снова.';
    return e.response.data?.message || 'Не удалось войти. Попробуйте ещё раз.';
}

function LoginForm() {
    const router = useRouter();
    const params = useSearchParams();
    const loginStore = useAuthStore((state) => state.login);

    const [email, setEmail] = useState('');
    const [password, setPassword] = useState('');
    const [remember, setRemember] = useState(true);
    const [isLoading, setIsLoading] = useState(false);
    const [error, setError] = useState('');
    const [wrongCredentials, setWrongCredentials] = useState(false);
    const { data: providers } = useAuthProviders();

    const handleLogin = async (e: React.FormEvent) => {
        e.preventDefault();
        setIsLoading(true);
        setError('');
        setWrongCredentials(false);
        try {
            const data = await authApi.login({ email: email.trim(), password });
            if (!data.tokens?.accessToken) throw new Error('no token');
            loginStore(data.user, data.tokens);
            track({ name: 'login', method: 'email' });

            const from = safeFrom(params.get('from'));
            const target = !data.user.isEmailVerified
                ? '/profile/verify'
                : from ?? (data.user.role === 'ADMIN' ? '/admin' : '/orders');
            router.push(target);
            router.refresh();
        } catch (err) {
            setError(errorText(err));
            const r = (err as { response?: { status?: number; data?: { code?: string } } })?.response;
            setWrongCredentials(r?.data?.code === 'AUTH_001' || (r?.status === 401 && r?.data?.code !== 'AUTH_007'));
        } finally {
            setIsLoading(false);
        }
    };

    return (
        <>
            <div className={s.head}>
                <div>
                    <h1 className={s.title}>Вход в систему</h1>
                    <p className={s.subtitle}>Используйте email, указанный при регистрации</p>
                </div>
                <Link href="/" className={s.homeLink}>На главную</Link>
            </div>

            {error && (
                <Banner tone="danger">
                    {error}
                    {wrongCredentials && providers?.google.enabled && (
                        <> Регистрировались через Google? Войдите через Google.</>
                    )}
                </Banner>
            )}

            <GoogleButton label="Войти через Google" from={safeFrom(params.get('from'))} withDivider />

            <form className={s.form} onSubmit={handleLogin} noValidate={false}>
                <Input
                    label="Email"
                    type="email"
                    autoComplete="email"
                    placeholder="aigerim.n@mail.kz"
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    required
                    autoFocus
                />
                <div>
                    <div className={s.labelRow}>
                        <span />
                        <Link href="/support" className={s.link}>Забыли пароль?</Link>
                    </div>
                    <PasswordInput
                        label="Пароль"
                        autoComplete="current-password"
                        value={password}
                        onChange={(e) => setPassword(e.target.value)}
                        required
                    />
                </div>
                <Checkbox
                    label={<span className="text-secondary">Запомнить меня на этом устройстве</span>}
                    checked={remember}
                    onChange={(e) => setRemember(e.target.checked)}
                />
                <Button type="submit" fullWidth size="lg" isLoading={isLoading} loadingText="Входим…">
                    Войти
                </Button>
            </form>

            <div className={s.footer}>
                <span>Нет аккаунта?</span>
                <Link href="/register" className={s.link}>Зарегистрироваться</Link>
            </div>
        </>
    );
}

export default function LoginPage() {
    return (
        <AuthLayout>
            <Suspense>
                <LoginForm />
            </Suspense>
        </AuthLayout>
    );
}
