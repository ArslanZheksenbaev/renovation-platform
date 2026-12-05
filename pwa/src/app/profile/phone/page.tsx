'use client';

import React, { Suspense, useEffect, useState } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { Button } from '@/components/Button';
import { Badge, Banner, Card, Input, OtpInput, PageHeader, PageLoader, PasswordInput } from '@/components/ui';
import { useAuthStore } from '@/store/auth';
import {
    usePhoneStatus, useConfirmChange, useConfirmVerify, useSendVerifyCode, useStartChange,
} from '@/hooks/usePhone';
import { phoneErrorText } from '@/lib/phoneErrors';
import { formatDateShort, formatPhone } from '@/utils/format';
import { formatPhoneInput, normalizePhone } from '@/utils/phone';
import type { PhoneCodeSent } from '@/types/phone';
import styles from './phone.module.css';

const RESEND_SECONDS = 60;

type Step = 'idle' | 'verifyCode' | 'changeForm' | 'changeCode';

/** Обратный отсчёт до повторной отправки */
function useCountdown() {
    const [left, setLeft] = useState(0);
    useEffect(() => {
        if (left <= 0) return;
        const id = setTimeout(() => setLeft((c) => c - 1), 1000);
        return () => clearTimeout(id);
    }, [left]);
    return [left, () => setLeft(RESEND_SECONDS)] as const;
}

function PhoneContent() {
    const router = useRouter();
    const onboarding = useSearchParams().get('onboarding') === '1';
    const user = useAuthStore((s) => s.user);
    const { data: status, isLoading, isError, refetch } = usePhoneStatus();

    const sendVerify = useSendVerifyCode();
    const confirmVerify = useConfirmVerify(onboarding ? 'onboarding' : 'profile');
    const startChange = useStartChange();
    const confirmChange = useConfirmChange();

    const [step, setStep] = useState<Step>('idle');
    const [sent, setSent] = useState<PhoneCodeSent | null>(null);
    const [code, setCode] = useState('');
    const [emailCode, setEmailCode] = useState('');
    const [newPhone, setNewPhone] = useState('');
    const [password, setPassword] = useState('');
    const [formError, setFormError] = useState('');
    const [error, setError] = useState('');
    const [done, setDone] = useState<'verified' | 'changed' | null>(null);
    const [left, restart] = useCountdown();

    if (isLoading) return <PageLoader />;

    const phone = status?.phone ?? user?.phone ?? '';
    const verified = status?.verified ?? user?.isPhoneVerified === true;
    const canChangeAt = status?.canChangeAt ?? null;
    const passwordRequired = status?.passwordRequired ?? true;

    const resetCodes = () => { setCode(''); setEmailCode(''); setError(''); };

    const startVerify = () => {
        setError('');
        sendVerify.mutate(undefined, {
            onSuccess: (res) => { setSent(res); setStep('verifyCode'); resetCodes(); restart(); },
            onError: (e) => setError(phoneErrorText(e)),
        });
    };

    const doConfirmVerify = () => {
        if (!sent) return;
        setError('');
        confirmVerify.mutate({ verificationId: sent.verificationId, code }, {
            onSuccess: () => { setDone('verified'); setStep('idle'); setSent(null); resetCodes(); },
            onError: (e) => setError(phoneErrorText(e)),
        });
    };

    const submitChange = (e?: React.FormEvent) => {
        e?.preventDefault();
        if (normalizePhone(newPhone).length !== 12) { setFormError('Телефон в формате +7 XXX XXX XX XX'); return; }
        if (passwordRequired && !password) { setFormError('Введите пароль'); return; }
        setFormError('');
        setError('');
        startChange.mutate(
            { newPhone: normalizePhone(newPhone), password: passwordRequired ? password : undefined },
            {
                onSuccess: (res) => { setSent(res); setStep('changeCode'); resetCodes(); restart(); },
                onError: (err) => setFormError(phoneErrorText(err)),
            },
        );
    };

    const doConfirmChange = () => {
        if (!sent) return;
        setError('');
        confirmChange.mutate(
            { verificationId: sent.verificationId, code, emailCode: sent.emailCodeRequired ? emailCode : undefined },
            {
                onSuccess: () => {
                    setDone('changed'); setStep('idle'); setSent(null); setNewPhone(''); setPassword(''); resetCodes();
                },
                // На этом шаге PHONE_005 — не введён код из письма; неверный любой из двух кодов даёт SMS_002
                onError: (err) => setError(phoneErrorText(err, { emailCode: true, twoCodes: sent.emailCodeRequired })),
            },
        );
    };

    const resendChange = () => {
        setError('');
        startChange.mutate(
            { newPhone: normalizePhone(newPhone), password: passwordRequired ? password : undefined },
            {
                onSuccess: (res) => { setSent(res); resetCodes(); restart(); },
                onError: (err) => setError(phoneErrorText(err)),
            },
        );
    };

    const codesReady = code.length === 6 && (!sent?.emailCodeRequired || emailCode.length === 6);

    return (
        <div className="container">
            <PageHeader
                title="Телефон"
                subtitle={onboarding
                    ? 'Подтвердите номер: на него придут коды для подписи договора'
                    : 'На этот номер приходят SMS-коды для подписи договора и актов.'}
            />

            <div className={styles.stack}>
                {isError && (
                    <Banner tone="danger" action={<Button size="sm" variant="secondary" onClick={() => refetch()}>Повторить</Button>}>
                        Не удалось загрузить статус телефона.
                    </Banner>
                )}
                {done === 'verified' && <Banner tone="success">Номер подтверждён.</Banner>}
                {done === 'changed' && <Banner tone="success">Номер изменён. Мы отправили письмо на ваш email.</Banner>}

                <Card>
                    <div className={styles.row}>
                        <div className={styles.value}>
                            <span className="mono">{formatPhone(phone)}</span>
                            {verified
                                ? <Badge tone="success" size="sm">Подтверждён</Badge>
                                : <Badge tone="warning" size="sm">Не подтверждён</Badge>}
                        </div>
                        {onboarding && step === 'idle' && (
                            <Button variant={verified ? 'primary' : 'secondary'} onClick={() => router.push('/orders')}>{verified ? 'Продолжить' : 'Позже'}</Button>
                        )}
                    </div>
                </Card>

                {step === 'idle' && (
                    <Card title="Действия">
                        <div className={styles.codeBlock}>
                            {error && <Banner tone="danger">{error}</Banner>}
                            <div className={styles.actions}>
                                {!verified && (
                                    <Button onClick={startVerify} isLoading={sendVerify.isPending} loadingText="Отправляем SMS…">
                                        Подтвердить
                                    </Button>
                                )}
                                <Button
                                    variant="secondary"
                                    disabled={!!canChangeAt}
                                    onClick={() => { setStep('changeForm'); setDone(null); setFormError(''); }}
                                >
                                    Сменить номер
                                </Button>
                            </div>
                            {canChangeAt && (
                                <span className="text-secondary">
                                    Сменить номер можно после {formatDateShort(canChangeAt)}. Срочно нужно — напишите в поддержку.
                                </span>
                            )}
                        </div>
                    </Card>
                )}

                {step === 'verifyCode' && sent && (
                    <Card title="Подтверждение номера">
                        <div className={styles.codeBlock}>
                            <p className="text-secondary">Код отправлен на <span className="mono">{sent.phoneMasked}</span></p>
                            <OtpInput value={code} onChange={setCode} autoFocus error={!!error} disabled={confirmVerify.isPending} />
                            {error && <Banner tone="danger">{error}</Banner>}
                            <button type="button" className={styles.linkBtn} onClick={startVerify} disabled={left > 0 || sendVerify.isPending}>
                                {left > 0 ? `Отправить ещё раз через ${left} с` : 'Отправить ещё раз'}
                            </button>
                            <div className={styles.actions}>
                                <Button variant="secondary" onClick={() => { setStep('idle'); resetCodes(); }} disabled={confirmVerify.isPending}>Отмена</Button>
                                <Button onClick={doConfirmVerify} disabled={code.length < 6} isLoading={confirmVerify.isPending} loadingText="Проверяем код…">
                                    Подтвердить
                                </Button>
                            </div>
                        </div>
                    </Card>
                )}

                {step === 'changeForm' && (
                    <Card title="Новый номер">
                        <form className={styles.codeBlock} onSubmit={submitChange} noValidate>
                            <Input
                                label="Новый номер"
                                type="tel"
                                autoComplete="tel"
                                mono
                                value={newPhone}
                                onChange={(e) => { setNewPhone(formatPhoneInput(e.target.value)); setFormError(''); }}
                                placeholder="+7 707 123 45 67"
                                error={passwordRequired ? undefined : formError || undefined}
                                hint={passwordRequired ? undefined : `Мы отправим код на email ${user?.email ?? 'аккаунта'}`}
                                required
                            />
                            {passwordRequired && (
                                <PasswordInput
                                    label="Пароль"
                                    autoComplete="current-password"
                                    value={password}
                                    onChange={(e) => { setPassword(e.target.value); setFormError(''); }}
                                    error={formError || undefined}
                                    hint="Подтвердите, что это вы"
                                    required
                                />
                            )}
                            <div className={styles.actions}>
                                <Button variant="secondary" onClick={() => { setStep('idle'); setFormError(''); setPassword(''); }} disabled={startChange.isPending}>
                                    Отмена
                                </Button>
                                <Button type="submit" isLoading={startChange.isPending} loadingText="Отправляем SMS…">
                                    Получить код
                                </Button>
                            </div>
                        </form>
                    </Card>
                )}

                {step === 'changeCode' && sent && (
                    <Card title="Подтверждение нового номера">
                        <div className={styles.codeBlock}>
                            <p className="text-secondary">SMS-код отправлен на <span className="mono">{sent.phoneMasked}</span></p>
                            <OtpInput value={code} onChange={setCode} autoFocus error={!!error} disabled={confirmChange.isPending} />
                            {sent.emailCodeRequired && (
                                <>
                                    <p className="text-secondary">Код из письма отправлен на {user?.email ?? 'ваш email'}</p>
                                    <OtpInput value={emailCode} onChange={setEmailCode} error={!!error} disabled={confirmChange.isPending} />
                                </>
                            )}
                            {error && <Banner tone="danger">{error}</Banner>}
                            <button type="button" className={styles.linkBtn} onClick={resendChange} disabled={left > 0 || startChange.isPending}>
                                {left > 0 ? `Отправить ещё раз через ${left} с` : 'Отправить ещё раз'}
                            </button>
                            <div className={styles.actions}>
                                <Button variant="secondary" onClick={() => { setStep('idle'); resetCodes(); }} disabled={confirmChange.isPending}>Отмена</Button>
                                <Button onClick={doConfirmChange} disabled={!codesReady} isLoading={confirmChange.isPending} loadingText="Проверяем код…">
                                    Сменить номер
                                </Button>
                            </div>
                        </div>
                    </Card>
                )}
            </div>
        </div>
    );
}

export default function PhonePage() {
    return (
        <Suspense fallback={<PageLoader />}>
            <PhoneContent />
        </Suspense>
    );
}
