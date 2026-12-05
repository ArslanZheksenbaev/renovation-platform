'use client';

import React, { useEffect, useRef, useState } from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { Button } from '@/components/Button';
import { Banner, Spinner } from '@/components/ui';
import { authApi } from '@/api/auth.api';
import {
    apiErrorCode,
    clearGoogleSession,
    googleErrorText,
    googleRedirectUri,
    readGoogleSession,
    safeFrom,
} from '@/lib/googleAuth';
import { track } from '@/lib/analytics/analytics';
import { useAuthStore } from '@/store/auth';
import { useGoogleSignupStore } from '@/store/googleSignup';

/** Колбэк OAuth: проверяет state, меняет code на сессию через бэкенд. Code одноразовый — эффект защищён от повторного запуска. */
export default function GoogleCallbackPage() {
    const router = useRouter();
    const login = useAuthStore((s) => s.login);
    const setSignup = useGoogleSignupStore((s) => s.set);
    const started = useRef(false);
    const [error, setError] = useState('');
    const [retryHref, setRetryHref] = useState('/login');

    useEffect(() => {
        if (started.current) return;
        started.current = true;

        const query = new URLSearchParams(window.location.search);
        const code = query.get('code');
        const state = query.get('state');
        const oauthError = query.get('error');
        const session = readGoogleSession();

        // Сразу убираем code/state из адреса и чистим хранилище
        window.history.replaceState(null, '', window.location.pathname);
        clearGoogleSession();

        if (oauthError === 'access_denied') {
            router.replace(session?.mode === 'link' ? '/profile/security' : '/login');
            return;
        }
        if (session?.mode === 'link') setRetryHref('/profile/security');
        if (oauthError) {
            // disallowed_useragent, invalid_request и т.п. — сессия тут ни при чём
            setError(oauthError === 'disallowed_useragent'
                ? 'Google не разрешает вход во встроенном браузере. Откройте страницу в Chrome или Safari.'
                : 'Google отклонил вход. Попробуйте ещё раз.');
            return;
        }

        if (!session || !state || state !== session.state || !code) {
            setError('Сессия входа устарела, попробуйте ещё раз');
            return;
        }

        const payload = {
            code,
            codeVerifier: session.codeVerifier,
            redirectUri: googleRedirectUri(),
            nonce: session.nonce,
        };

        (async () => {
            try {
                if (session.mode === 'link') {
                    await authApi.googleLink(payload);
                    useAuthStore.getState().updateProfile({ googleLinked: true });
                    track({ name: 'google_link', source: 'profile' });
                    router.replace('/profile/security?google=linked');
                    return;
                }
                const res = await authApi.googleSignIn(payload);
                if (res.status === 'AUTHENTICATED' && res.user && res.accessToken) {
                    login(res.user, { accessToken: res.accessToken, refreshToken: res.refreshToken ?? '', expiresIn: 3600 });
                    track({ name: 'login', method: 'google' });
                    if (res.profileReviewRequired) {
                        // Аккаунт был создан без подтверждения email: телефон и данные мог ввести не владелец
                        router.replace('/profile?review=google');
                        return;
                    }
                    const from = safeFrom(session.from);
                    router.replace(from ?? (res.user.role === 'ADMIN' ? '/admin' : '/orders'));
                    return;
                }
                if (res.status === 'PROFILE_REQUIRED' && res.signupTicket) {
                    setSignup({ signupTicket: res.signupTicket, prefill: res.prefill, role: session.role ?? null });
                    router.replace('/register/google');
                    return;
                }
                setError(googleErrorText('AUTH_008'));
            } catch (err) {
                const { code: errCode, status, noResponse } = apiErrorCode(err);
                if (session.mode === 'link') {
                    router.replace(`/profile/security?google=error&code=${encodeURIComponent(errCode ?? '')}`);
                    return;
                }
                setError(noResponse ? 'Нет соединения с сервером. Попробуйте ещё раз.' : googleErrorText(errCode, status));
            }
        })();
    }, [router, login, setSignup]);

    if (error) {
        return (
            <div className="container container-narrow" style={{ paddingTop: 64, display: 'grid', gap: 16 }}>
                <Banner tone="danger">{error}</Banner>
                <div><Button href={retryHref}>{retryHref === '/login' ? 'Вернуться ко входу' : 'Вернуться в профиль'}</Button></div>
                <Link href="/support" className="text-secondary">Написать в поддержку</Link>
            </div>
        );
    }

    return (
        <div style={{ minHeight: '60vh', display: 'grid', placeItems: 'center', gap: 12, justifyItems: 'center' }}>
            <Spinner />
            <p className="text-secondary">Входим…</p>
        </div>
    );
}
