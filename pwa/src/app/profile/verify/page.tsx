'use client';

import React, { useEffect, useState } from 'react';
import { useRouter } from 'next/navigation';
import { CheckCircle2, Mail } from 'lucide-react';
import { Button } from '@/components/Button';
import { Banner, Card, OtpInput } from '@/components/ui';
import { authApi } from '@/api/auth.api';
import { track } from '@/lib/analytics/analytics';
import { useAuthStore } from '@/store/auth';
import styles from './verify.module.css';

function maskEmail(email?: string): string {
    if (!email) return 'вашу почту';
    const [name, domain] = email.split('@');
    return `${name.slice(0, 1)}***@${domain}`;
}

function errorText(err: unknown): string {
    const e = err as { response?: { data?: { code?: string; message?: string } } };
    switch (e?.response?.data?.code) {
        case 'EMAIL_002': return 'Неверный код. Проверьте письмо и попробуйте ещё раз.';
        case 'EMAIL_003': return 'Срок действия кода истёк. Запросите новый.';
        case 'EMAIL_004': return 'Слишком много запросов. Попробуйте позже.';
        case 'EMAIL_001': return 'Email уже подтверждён.';
    }
    return e?.response?.data?.message || 'Не удалось подтвердить email.';
}

/** Подтверждение email 6-значным кодом из письма */
export default function VerifyEmailPage() {
    const router = useRouter();
    const { user, updateProfile } = useAuthStore();
    const [otp, setOtp] = useState('');
    const [isLoading, setIsLoading] = useState(false);
    const [error, setError] = useState<string | null>(null);
    const [done, setDone] = useState(false);
    const [cooldown, setCooldown] = useState(0);
    const [isResending, setIsResending] = useState(false);
    const home = user?.role === 'ADMIN' ? '/admin' : user?.role === 'BRIGADE' ? '/profile/edit' : '/orders';

    useEffect(() => {
        if (user?.isEmailVerified && !done) router.replace(home);
    }, [user, done, home, router]);

    useEffect(() => {
        if (cooldown <= 0) return;
        const id = setTimeout(() => setCooldown((c) => c - 1), 1000);
        return () => clearTimeout(id);
    }, [cooldown]);

    const verify = async (code = otp) => {
        if (code.length < 6) return;
        setIsLoading(true);
        setError(null);
        try {
            await authApi.verifyEmail(code);
            track({ name: 'email_verified' });
            updateProfile({ isEmailVerified: true });
            setDone(true);
            setTimeout(() => router.push(home), 1800);
        } catch (err) {
            setError(errorText(err));
        } finally {
            setIsLoading(false);
        }
    };

    const resend = async () => {
        setIsResending(true);
        setError(null);
        try {
            await authApi.resendVerification();
            setCooldown(60);
        } catch (err) {
            setError(errorText(err));
        } finally {
            setIsResending(false);
        }
    };

    return (
        <div className="container container-narrow">
            <Card className={styles.card}>
                {done ? (
                    <div className={styles.center}>
                        <span className={`${styles.icon} ${styles.iconOk}`}><CheckCircle2 size={28} /></span>
                        <h1 className={styles.title}>Email подтверждён!</h1>
                        <p className="text-secondary">Сейчас вы будете перенаправлены дальше.</p>
                    </div>
                ) : (
                    <div className={styles.center}>
                        <span className={styles.icon}><Mail size={28} /></span>
                        <h1 className={styles.title}>Подтверждение email</h1>
                        <p className="text-secondary">
                            Мы отправили 6-значный код на <b>{maskEmail(user?.email)}</b>. Введите его ниже.
                        </p>
                        <OtpInput
                            value={otp}
                            onChange={(v) => { setOtp(v); setError(null); if (v.length === 6) verify(v); }}
                            error={!!error}
                            autoFocus
                            disabled={isLoading}
                        />
                        {error && <Banner tone="danger">{error}</Banner>}
                        <Button fullWidth size="lg" onClick={() => verify()} disabled={otp.length < 6} isLoading={isLoading} loadingText="Проверяем…">
                            Подтвердить
                        </Button>
                        <button type="button" className={styles.resend} onClick={resend} disabled={cooldown > 0 || isResending}>
                            {cooldown > 0 ? `Отправить код повторно через ${cooldown} с` : isResending ? 'Отправляем…' : 'Отправить код повторно'}
                        </button>
                        <p className={styles.hint}>Не пришло письмо? Проверьте папку «Спам» или напишите в поддержку.</p>
                    </div>
                )}
            </Card>
        </div>
    );
}
