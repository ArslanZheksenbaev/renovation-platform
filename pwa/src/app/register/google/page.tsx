'use client';

import React, { useEffect, useState } from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { AuthLayout, authStyles as s } from '@/components/auth/AuthLayout';
import { GoogleButton } from '@/components/auth/GoogleButton';
import { RoleCards } from '@/components/auth/RoleCards';
import { Button } from '@/components/Button';
import { Banner, Checkbox, Input, Select } from '@/components/ui';
import { authApi } from '@/api/auth.api';
import { apiErrorCode, googleErrorText } from '@/lib/googleAuth';
import { track } from '@/lib/analytics/analytics';
import { roleParam } from '@/lib/analytics/events';
import { useAuthStore } from '@/store/auth';
import { useGoogleSignupStore } from '@/store/googleSignup';
import { formatPhoneInput, normalizePhone } from '@/utils/phone';
import type { UserRole } from '@/types/auth';

const CITIES = ['Алматы', 'Астана', 'Шымкент', 'Караганда', 'Актобе', 'Тараз', 'Павлодар', 'Усть-Каменогорск', 'Семей', 'Атырау', 'Костанай', 'Кызылорда'];

interface Errors {
    fullName?: string;
    phone?: string;
}

function Expired({ text }: { text: string }) {
    return (
        <>
            <div className={s.head}>
                <h1 className={s.title}>Регистрация через Google</h1>
            </div>
            <Banner tone="warning">{text}</Banner>
            <GoogleButton label="Войти через Google ещё раз" />
            <div className={s.footer}>
                <Link href="/login" className={s.link}>Ко входу</Link>
            </div>
        </>
    );
}

function GoogleProfileForm({ ticket, email, initialName, initialRole }: {
    ticket: string;
    email: string;
    initialName: string;
    initialRole: UserRole | null;
}) {
    const router = useRouter();
    const login = useAuthStore((st) => st.login);
    const clear = useGoogleSignupStore((st) => st.clear);

    const [role, setRole] = useState<UserRole>(initialRole ?? 'CUSTOMER');
    const [fullName, setFullName] = useState(initialName);
    const [phone, setPhone] = useState('');
    const [city, setCity] = useState('Алматы');
    const [acceptTerms, setAcceptTerms] = useState(false);
    const [acceptPd, setAcceptPd] = useState(false);
    const [errors, setErrors] = useState<Errors>({});
    const [error, setError] = useState('');
    const [expired, setExpired] = useState(false);
    const [isLoading, setIsLoading] = useState(false);

    useEffect(() => {
        track({ name: 'sign_up_start', method: 'google', role: roleParam(initialRole ?? 'CUSTOMER') });
    }, [initialRole]);

    if (expired) {
        return <Expired text="Прошло слишком много времени. Начните вход через Google заново." />;
    }

    const submit = async (e: React.FormEvent) => {
        e.preventDefault();
        const er: Errors = {};
        if (fullName.trim().length < 2) er.fullName = 'Укажите ФИО (от 2 символов)';
        if (normalizePhone(phone).length !== 12) er.phone = 'Телефон в формате +7 XXX XXX XX XX';
        setErrors(er);
        if (Object.keys(er).length) return;

        setIsLoading(true);
        setError('');
        try {
            const data = await authApi.googleComplete({
                signupTicket: ticket,
                role,
                phone: normalizePhone(phone),
                fullName: fullName.trim(),
                city,
                acceptTerms: true,
            });
            if (!data.tokens?.accessToken) throw new Error('no token');
            login(data.user, data.tokens);
            track({ name: 'sign_up', method: 'google', role: roleParam(role) });
            clear();
            router.replace('/profile/phone?onboarding=1');
        } catch (err) {
            const { code, status, noResponse } = apiErrorCode(err);
            if (code === 'AUTH_014') setExpired(true);
            else if (code === 'AUTH_006') setErrors({ phone: googleErrorText(code) });
            else setError(noResponse ? 'Нет соединения с сервером. Попробуйте ещё раз.' : googleErrorText(code, status));
        } finally {
            setIsLoading(false);
        }
    };

    return (
        <>
            <div className={s.head}>
                <div>
                    <h1 className={s.title}>Почти готово</h1>
                    <p className={s.subtitle}>Осталось заполнить данные для аккаунта</p>
                </div>
            </div>

            <form className={s.form} onSubmit={submit} noValidate>
                {error && <Banner tone="danger">{error}</Banner>}

                {!initialRole && <RoleCards value={role} onChange={setRole} />}

                <Input label="Email" type="email" value={email} readOnly hint="из Google" />
                <Input
                    label={role === 'BRIGADE' ? 'ФИО руководителя или название бригады' : 'ФИО'}
                    autoComplete="name"
                    value={fullName}
                    onChange={(e) => { setFullName(e.target.value); setErrors((x) => ({ ...x, fullName: undefined })); }}
                    error={errors.fullName}
                    required
                />
                <Input
                    label="Телефон"
                    type="tel"
                    autoComplete="tel"
                    mono
                    value={phone}
                    onChange={(e) => { setPhone(formatPhoneInput(e.target.value)); setErrors((x) => ({ ...x, phone: undefined })); }}
                    error={errors.phone}
                    hint={errors.phone ? undefined : 'На него придёт SMS для подписи договора'}
                    placeholder="+7 707 123 45 67"
                    required
                />
                <Select label="Город" value={city} onChange={(e) => setCity(e.target.value)}>
                    {CITIES.map((c) => <option key={c} value={c}>{c}</option>)}
                </Select>

                <div className={s.consents}>
                    <Checkbox
                        checked={acceptTerms}
                        onChange={(e) => setAcceptTerms(e.target.checked)}
                        label={<span className="text-secondary">Принимаю условия <Link href="/terms" target="_blank">публичной оферты</Link></span>}
                    />
                    <Checkbox
                        checked={acceptPd}
                        onChange={(e) => setAcceptPd(e.target.checked)}
                        label={<span className="text-secondary">Даю согласие на <Link href="/privacy" target="_blank">сбор и обработку персональных данных</Link></span>}
                    />
                </div>

                <Button
                    type="submit"
                    fullWidth
                    size="lg"
                    isLoading={isLoading}
                    loadingText="Создаём аккаунт…"
                    disabled={!acceptTerms || !acceptPd}
                >
                    Создать аккаунт
                </Button>
            </form>
        </>
    );
}

export default function RegisterGooglePage() {
    const { signupTicket, prefill, role } = useGoogleSignupStore();

    return (
        <AuthLayout>
            {signupTicket && prefill ? (
                <GoogleProfileForm
                    ticket={signupTicket}
                    email={prefill.email}
                    initialName={prefill.fullName}
                    initialRole={role}
                />
            ) : (
                <Expired text="Данные входа через Google не найдены или устарели. Войдите через Google ещё раз." />
            )}
        </AuthLayout>
    );
}
