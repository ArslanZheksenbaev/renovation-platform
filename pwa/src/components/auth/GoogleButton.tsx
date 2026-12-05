'use client';

import React, { useState } from 'react';
import { Banner } from '@/components/ui';
import { Button } from '@/components/Button';
import { useAuthProviders } from '@/hooks/useAuthProviders';
import { isEmbeddedBrowser, startGoogleAuth } from '@/lib/googleAuth';
import type { UserRole } from '@/types/auth';
import styles from './GoogleButton.module.css';

function GoogleLogo() {
    return (
        <svg className={styles.logo} width="18" height="18" viewBox="0 0 48 48" aria-hidden>
            <path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z" />
            <path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z" />
            <path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z" />
            <path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z" />
        </svg>
    );
}

/** Разделитель «или» между Google-кнопкой и формой */
export function OrDivider() {
    return <div className={styles.divider} role="separator"><span>или</span></div>;
}

interface Props {
    label: 'Войти через Google' | 'Зарегистрироваться через Google' | 'Войти через Google ещё раз' | 'Привязать Google';
    mode?: 'login' | 'link';
    from?: string;
    role?: UserRole;
    /** Показывать разделитель «или» под кнопкой */
    withDivider?: boolean;
}

/** Кнопка Google по гайдлайнам бренда. Не рендерится, если вход через Google выключен. */
export function GoogleButton({ label, mode = 'login', from, role, withDivider }: Props) {
    const { data: providers } = useAuthProviders();
    const [embedded, setEmbedded] = useState(false);
    const [copied, setCopied] = useState(false);
    const [busy, setBusy] = useState(false);
    const [failed, setFailed] = useState(false);

    const google = providers?.google;
    if (!google || google.enabled !== true) return null;

    const onClick = async () => {
        if (google.mode !== 'stub' && isEmbeddedBrowser()) {
            setEmbedded(true);
            return;
        }
        setBusy(true);
        setFailed(false);
        try {
            await startGoogleAuth({ mode, from, role, clientId: google.clientId, providerMode: google.mode });
        } catch {
            setFailed(true);
            setBusy(false);
        }
    };

    const copyLink = async () => {
        try {
            await navigator.clipboard.writeText(window.location.href);
            setCopied(true);
        } catch {
            setCopied(false);
        }
    };

    return (
        <>
            <div className={styles.wrap}>
                <button type="button" className={styles.btn} onClick={onClick} disabled={busy}>
                    <GoogleLogo />
                    <span>{label}</span>
                </button>
                {failed && <Banner tone="danger">Не удалось начать вход через Google. Попробуйте ещё раз.</Banner>}
                {embedded && (
                    <Banner tone="warning">
                        <span className={styles.hint}>
                            <span>Вход через Google не работает во встроенном браузере. Откройте страницу в Chrome или Safari.</span>
                            <Button size="sm" variant="secondary" onClick={copyLink}>
                                {copied ? 'Ссылка скопирована' : 'Скопировать ссылку'}
                            </Button>
                        </span>
                    </Banner>
                )}
            </div>
            {withDivider && <OrDivider />}
        </>
    );
}
