'use client';

import React, { Suspense, useEffect, useMemo, useState } from 'react';
import Link from 'next/link';
import { useRouter, useSearchParams } from 'next/navigation';
import { AuthLayout, authStyles as s } from '@/components/auth/AuthLayout';
import { Button } from '@/components/Button';
import { Banner, Checkbox, Input, PasswordInput, Select } from '@/components/ui';
import { authApi } from '@/api/auth.api';
import { GoogleButton } from '@/components/auth/GoogleButton';
import { RoleCards } from '@/components/auth/RoleCards';
import { track } from '@/lib/analytics/analytics';
import { roleParam } from '@/lib/analytics/events';
import { useAuthStore } from '@/store/auth';
import { formatPhoneInput, normalizePhone } from '@/utils/phone';
import type { UserRole } from '@/types/auth';

const CITIES = ['Алматы', 'Астана', 'Шымкент', 'Караганда', 'Актобе', 'Тараз', 'Павлодар', 'Усть-Каменогорск', 'Семей', 'Атырау', 'Костанай', 'Кызылорда'];

/** Оценка надёжности пароля: 0–3 */
function passwordScore(p: string): number {
    if (p.length < 8) return p.length ? 1 : 0;
    let score = 1;
    if (/[A-ZА-Я]/.test(p) && /[a-zа-я]/.test(p)) score++;
    if (/\d/.test(p) && (/[^\w]/.test(p) || p.length >= 12)) score++;
    return score;
}

const STRENGTH = [
    { label: '', color: 'var(--surface-muted)' },
    { label: 'Слабый', color: 'var(--danger)' },
    { label: 'Средний', color: 'var(--warning)' },
    { label: 'Надёжный', color: 'var(--success)' },
];

interface Errors {
    fullName?: string;
    email?: string;
    phone?: string;
    password?: string;
    password2?: string;
}

function apiError(err: unknown): { field?: keyof Errors; message: string } {
    const e = err as { response?: { data?: { code?: string; message?: string; details?: Record<string, string> } } };
    const code = e?.response?.data?.code;
    if (code === 'AUTH_005') return { field: 'email', message: 'Этот email уже зарегистрирован' };
    if (code === 'AUTH_006') return { field: 'phone', message: 'Этот телефон уже зарегистрирован' };
    if (!e?.response) return { message: 'Нет соединения с сервером. Попробуйте ещё раз.' };
    return { message: e.response.data?.message || 'Не удалось зарегистрироваться. Попробуйте ещё раз.' };
}

function RegisterForm() {
    const router = useRouter();
    const params = useSearchParams();
    const login = useAuthStore((st) => st.login);

    const initialRole = params.get('role') === 'BRIGADE' ? 'BRIGADE' : 'CUSTOMER';
    const [step, setStep] = useState<1 | 2>(params.get('role') ? 2 : 1);
    const [role, setRole] = useState<UserRole>(initialRole);
    const [form, setForm] = useState({ fullName: '', email: '', phone: '', city: 'Алматы', password: '', password2: '' });
    const [acceptTerms, setAcceptTerms] = useState(false);
    const [acceptPd, setAcceptPd] = useState(false);
    const [errors, setErrors] = useState<Errors>({});
    const [error, setError] = useState('');
    const [isLoading, setIsLoading] = useState(false);

    useEffect(() => {
        if (step === 2) track({ name: 'sign_up_start', method: 'email', role: roleParam(role) });
    }, [step, role]);

    const score = useMemo(() => passwordScore(form.password), [form.password]);
    const set = (k: keyof typeof form) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) => {
        setForm((f) => ({ ...f, [k]: k === 'phone' ? formatPhoneInput(e.target.value) : e.target.value }));
        setErrors((er) => ({ ...er, [k]: undefined }));
    };

    const validate = (): Errors => {
        const er: Errors = {};
        const name = form.fullName.trim();
        if (name.length < 2) er.fullName = 'Укажите ФИО (от 2 символов)';
        if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim())) er.email = 'Укажите корректный email';
        if (normalizePhone(form.phone).length !== 12) er.phone = 'Телефон в формате +7 XXX XXX XX XX';
        if (form.password.length < 8 || form.password.length > 64) er.password = 'Пароль — от 8 до 64 символов';
        if (form.password2 !== form.password) er.password2 = 'Пароли не совпадают';
        return er;
    };

    const submit = async (e: React.FormEvent) => {
        e.preventDefault();
        const er = validate();
        setErrors(er);
        if (Object.keys(er).length) return;
        setIsLoading(true);
        setError('');
        try {
            const data = await authApi.register({
                fullName: form.fullName.trim(),
                email: form.email.trim(),
                phone: normalizePhone(form.phone),
                city: form.city,
                password: form.password,
                role,
            });
            if (!data.tokens?.accessToken) throw new Error('no token');
            login(data.user, data.tokens);
            track({ name: 'sign_up', method: 'email', role: roleParam(role) });
            router.push('/profile/verify');
        } catch (err) {
            const { field, message } = apiError(err);
            if (field) setErrors((x) => ({ ...x, [field]: message }));
            else setError(message);
        } finally {
            setIsLoading(false);
        }
    };

    return (
        <>
            <div className={s.head}>
                <div>
                    <h1 className={s.title}>Регистрация</h1>
                    <p className={s.subtitle}>
                        Шаг {step} из 2 · {step === 1 ? 'Выберите роль' : role === 'BRIGADE' ? 'Данные бригады' : 'Данные аккаунта'}
                    </p>
                </div>
                <div className={s.dots} aria-hidden>
                    <span className={`${s.dot} ${s.dotOn}`} />
                    <span className={`${s.dot} ${step === 2 ? s.dotOn : ''}`} />
                </div>
            </div>

            {step === 1 ? (
                <div className={s.form}>
                    <RoleCards value={role} onChange={setRole} />
                    <Button fullWidth size="lg" onClick={() => setStep(2)}>Продолжить</Button>
                    <GoogleButton label="Зарегистрироваться через Google" role={role} />
                </div>
            ) : (
                <form className={s.form} onSubmit={submit} noValidate>
                    {error && <Banner tone="danger">{error}</Banner>}
                    <div className={s.grid}>
                        <Input
                            className={s.full}
                            label={role === 'BRIGADE' ? 'ФИО руководителя или название бригады' : 'ФИО'}
                            autoComplete="name"
                            value={form.fullName}
                            onChange={set('fullName')}
                            error={errors.fullName}
                            placeholder="Айгерим Нурланова"
                            required
                        />
                        <Input
                            label="Email"
                            type="email"
                            autoComplete="email"
                            value={form.email}
                            onChange={set('email')}
                            error={errors.email}
                            placeholder="aigerim.n@mail.kz"
                            required
                        />
                        <Input
                            label="Телефон"
                            type="tel"
                            autoComplete="tel"
                            mono
                            value={form.phone}
                            onChange={set('phone')}
                            error={errors.phone}
                            hint={errors.phone ? undefined : 'На него придёт SMS для подписи договора'}
                            placeholder="+7 707 123 45 67"
                            required
                        />
                        <Select className={s.full} label="Город" value={form.city} onChange={set('city')}>
                            {CITIES.map((c) => <option key={c} value={c}>{c}</option>)}
                        </Select>
                        <div>
                            <PasswordInput
                                label="Пароль (8–64 символа)"
                                autoComplete="new-password"
                                value={form.password}
                                onChange={set('password')}
                                error={errors.password}
                                maxLength={64}
                                required
                            />
                            {form.password && (
                                <div className={s.strength} style={{ marginTop: 6, color: STRENGTH[score].color }}>
                                    {[1, 2, 3].map((i) => (
                                        <span key={i} style={{ background: i <= score ? STRENGTH[score].color : undefined }} />
                                    ))}
                                    <span>{STRENGTH[score].label}</span>
                                </div>
                            )}
                        </div>
                        <PasswordInput
                            label="Повтор пароля"
                            autoComplete="new-password"
                            value={form.password2}
                            onChange={set('password2')}
                            error={errors.password2}
                            maxLength={64}
                            required
                        />
                    </div>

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

                    <div className={s.actionsRow}>
                        <Button variant="secondary" size="lg" onClick={() => setStep(1)} disabled={isLoading}>Назад</Button>
                        <Button
                            type="submit"
                            size="lg"
                            isLoading={isLoading}
                            loadingText="Создаём аккаунт…"
                            disabled={!acceptTerms || !acceptPd}
                        >
                            Создать аккаунт
                        </Button>
                    </div>
                </form>
            )}

            <div className={s.footer}>
                <span>Уже есть аккаунт?</span>
                <Link href="/login" className={s.link}>Войти</Link>
            </div>
        </>
    );
}

export default function RegisterPage() {
    return (
        <AuthLayout wide>
            <Suspense>
                <RegisterForm />
            </Suspense>
        </AuthLayout>
    );
}
