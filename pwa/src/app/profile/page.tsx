'use client';

import React, { useEffect, useRef, useState } from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useQueryClient } from '@tanstack/react-query';
import { BadgeCheck, Camera, ChevronRight, CreditCard, HelpCircle, LogOut, Pencil, Settings, Shield, Star, TrendingUp, Wallet } from 'lucide-react';
import { Button } from '@/components/Button';
import { Avatar } from '@/components/Avatar';
import { Badge, Banner, Card, Input, PageHeader, PageLoader, Select, cx } from '@/components/ui';
import { useAuthStore } from '@/store/auth';
import { useMyBrigade } from '@/hooks/useBrigades';
import { userKeys } from '@/hooks/useCurrentUser';
import { usersApi } from '@/api/users.api';
import { authApi } from '@/api/auth.api';
import { formatDateShort, formatPhone } from '@/utils/format';
import styles from './profile.module.css';

const CITIES = ['Алматы', 'Астана', 'Шымкент', 'Караганда', 'Актобе', 'Тараз', 'Павлодар', 'Усть-Каменогорск', 'Семей', 'Атырау', 'Костанай', 'Кызылорда'];
const ROLE_TEXT = { CUSTOMER: 'Заказчик', BRIGADE: 'Бригада', ADMIN: 'Администратор' } as const;

function PhoneAction({ verified }: { verified: boolean }) {
    return <Link href="/profile/phone">{verified ? 'Изменить' : 'Подтвердить'}</Link>;
}

export default function ProfilePage() {
    const router = useRouter();
    const queryClient = useQueryClient();
    const { user, logout, updateProfile } = useAuthStore();
    const isBrigade = user?.role === 'BRIGADE';
    const { data: brigade } = useMyBrigade(isBrigade);

    const [editing, setEditing] = useState(false);
    // ?review=google: Google привязан к аккаунту, созданному без подтверждения email, — данные мог ввести не владелец
    const [googleReview, setGoogleReview] = useState(false);
    useEffect(() => {
        if (new URLSearchParams(window.location.search).get('review') === 'google') {
            setGoogleReview(true);
            window.history.replaceState(null, '', window.location.pathname);
        }
    }, []);
    const [form, setForm] = useState({ fullName: '', iin: '', city: '' });
    const [saving, setSaving] = useState(false);
    const [uploading, setUploading] = useState(false);
    const [message, setMessage] = useState<{ tone: 'success' | 'danger'; text: string } | null>(null);
    const fileRef = useRef<HTMLInputElement>(null);

    if (!user) return <PageLoader />;

    const startEdit = () => {
        setForm({ fullName: user.fullName ?? '', iin: user.iin ?? '', city: user.city ?? 'Алматы' });
        setMessage(null);
        setEditing(true);
    };

    const save = async (e: React.FormEvent) => {
        e.preventDefault();
        if (form.iin && !/^\d{12}$/.test(form.iin)) {
            setMessage({ tone: 'danger', text: 'ИИН должен содержать 12 цифр.' });
            return;
        }
        setSaving(true);
        setMessage(null);
        try {
            const updated = await usersApi.updateMe({ fullName: form.fullName.trim(), city: form.city, iin: form.iin || undefined });
            updateProfile(updated);
            queryClient.invalidateQueries({ queryKey: userKeys.me });
            setEditing(false);
            setMessage({ tone: 'success', text: 'Данные профиля сохранены.' });
        } catch (err) {
            const e2 = err as { response?: { data?: { message?: string } } };
            setMessage({ tone: 'danger', text: e2?.response?.data?.message || 'Не удалось сохранить профиль.' });
        } finally {
            setSaving(false);
        }
    };

    const uploadAvatar = async (file?: File) => {
        if (!file) return;
        if (!file.type.startsWith('image/') || file.size > 5 * 1024 * 1024) {
            setMessage({ tone: 'danger', text: 'Аватар: изображение до 5 МБ.' });
            return;
        }
        setUploading(true);
        try {
            const res = await usersApi.uploadAvatar(file);
            updateProfile({ avatarUrl: res.avatarUrl });
            setMessage({ tone: 'success', text: 'Фото профиля обновлено.' });
        } catch {
            setMessage({ tone: 'danger', text: 'Не удалось загрузить фото.' });
        } finally {
            setUploading(false);
            if (fileRef.current) fileRef.current.value = '';
        }
    };

    const handleLogout = async () => {
        try { await authApi.logout(); } catch { /* токены удаляем локально в любом случае */ }
        logout();
        router.push('/login');
    };

    const links = [
        { href: '/profile/payments', label: 'Оплаты', icon: <Wallet size={20} /> },
        ...(isBrigade ? [{ href: '/profile/requisites', label: 'Реквизиты для оплаты', icon: <CreditCard size={20} /> }] : []),
        ...(isBrigade ? [{ href: '/profile/verify/documents', label: 'Верификация документов', icon: <BadgeCheck size={20} /> }] : []),
        { href: '/profile/security', label: 'Безопасность', icon: <Shield size={20} /> },
        { href: '/settings', label: 'Настройки', icon: <Settings size={20} /> },
        { href: '/support', label: 'Поддержка', icon: <HelpCircle size={20} /> },
    ];

    return (
        <div className="container">
            <PageHeader title="Профиль" subtitle="Персональные данные для договоров подряда, верификации и уведомлений." />

            {!user.isEmailVerified && (
                <Banner tone="warning" action={<Button size="sm" href="/profile/verify">Ввести код</Button>}>
                    Подтвердите email: мы отправили 6-значный код на {user.email}.
                </Banner>
            )}
            {googleReview && (
                <Banner tone="warning" action={<Button size="sm" variant="secondary" href="/profile/phone">Сменить телефон</Button>}>
                    Вход через Google привязан к аккаунту, который был зарегистрирован с вашим email, но email не был
                    подтверждён. Вход по паролю отключён. Проверьте ФИО, город и телефон: если телефон не ваш, смените
                    его — на него приходят SMS для подписи договора.
                </Banner>
            )}
            {message && <Banner tone={message.tone}>{message.text}</Banner>}

            <div className={styles.layout}>
                <div className={styles.main}>
                    <Card>
                        <div className={styles.identity}>
                            <div className={styles.identityMain}>
                                <div className={styles.avatarWrap}>
                                    <Avatar name={user.fullName} src={user.avatarUrl} size="lg" />
                                    <button
                                        type="button"
                                        className={styles.avatarBtn}
                                        aria-label="Изменить фото"
                                        onClick={() => fileRef.current?.click()}
                                        disabled={uploading}
                                    >
                                        <Camera size={15} />
                                    </button>
                                    <input ref={fileRef} type="file" accept="image/*" hidden onChange={(e) => uploadAvatar(e.target.files?.[0])} />
                                </div>
                                <div className={styles.identityText}>
                                    <div className={styles.nameRow}>
                                        <h2 className={styles.name}>{user.fullName}</h2>
                                        <Badge tone="primary" size="sm">{ROLE_TEXT[user.role]}</Badge>
                                        {isBrigade && brigade?.isVerified && <Badge tone="success" size="sm" icon={<BadgeCheck size={14} />}>Верифицирована</Badge>}
                                        {isBrigade && brigade && !brigade.isVerified && (
                                            <Badge tone="warning" size="sm">{brigade.verificationDocsCount > 0 ? 'На проверке' : 'Не верифицирована'}</Badge>
                                        )}
                                    </div>
                                    {isBrigade && brigade && (
                                        <span className={styles.rating}>
                                            <Star size={16} className={styles.star} />
                                            <b className="tabular">{brigade.rating ? brigade.rating.toFixed(1).replace('.', ',') : '—'}</b>
                                            <span className="text-secondary">· {brigade.totalOrders} заказов{brigade.experienceYears ? ` · ${brigade.experienceYears} лет опыта` : ''}</span>
                                        </span>
                                    )}
                                    <p className="text-secondary">
                                        {user.createdAt ? `На платформе с ${formatDateShort(user.createdAt)}` : ''}{user.city ? ` · г. ${user.city}` : ''}
                                    </p>
                                </div>
                            </div>
                            {!editing && <Button variant="secondary" onClick={startEdit} icon={<Pencil size={16} />}>Редактировать</Button>}
                        </div>

                        {editing ? (
                            <form className={styles.form} onSubmit={save}>
                                <div className={styles.grid}>
                                    <Input label="ФИО" required value={form.fullName} onChange={(e) => setForm({ ...form, fullName: e.target.value })} minLength={2} maxLength={255} />
                                    <Input
                                        label="ИИН (12 цифр)"
                                        mono
                                        inputMode="numeric"
                                        maxLength={12}
                                        value={form.iin}
                                        onChange={(e) => setForm({ ...form, iin: e.target.value.replace(/\D/g, '') })}
                                        hint="Подставляется в договор подряда"
                                    />
                                    <Input label="Телефон" mono value={formatPhone(user.phone)} readOnly hint="Номер для SMS-подписи договора" addon={<PhoneAction verified={user.isPhoneVerified === true} />} />
                                    <Select label="Город" value={form.city} onChange={(e) => setForm({ ...form, city: e.target.value })}>
                                        {CITIES.map((c) => <option key={c} value={c}>{c}</option>)}
                                    </Select>
                                </div>
                                <div className={styles.formActions}>
                                    <Button variant="secondary" onClick={() => setEditing(false)} disabled={saving}>Отмена</Button>
                                    <Button type="submit" isLoading={saving} loadingText="Сохраняем…">Сохранить изменения</Button>
                                </div>
                            </form>
                        ) : (
                            <dl className={styles.details}>
                                <div><dt>ФИО</dt><dd>{user.fullName}</dd></div>
                                <div><dt>ИИН (12 цифр)</dt><dd className="mono">{user.iin || <span className="text-muted">Не указан</span>}</dd></div>
                                <div>
                                    <dt>Email</dt>
                                    <dd className={styles.inline}>
                                        {user.email}
                                        {user.isEmailVerified
                                            ? <Badge tone="success" size="sm">Подтверждён</Badge>
                                            : <Badge tone="warning" size="sm">Не подтверждён</Badge>}
                                    </dd>
                                </div>
                                <div>
                                    <dt>Телефон</dt>
                                    <dd className={styles.inline}>
                                        <span className="mono">{formatPhone(user.phone)}</span>
                                        {user.isPhoneVerified === true
                                            ? <Badge tone="success" size="sm">Подтверждён</Badge>
                                            : <Badge tone="warning" size="sm">Не подтверждён</Badge>}
                                        <PhoneAction verified={user.isPhoneVerified === true} />
                                    </dd>
                                </div>
                                <div><dt>Город</dt><dd>{user.city || '—'}</dd></div>
                                <div><dt>Роль в системе</dt><dd>{ROLE_TEXT[user.role]}</dd></div>
                            </dl>
                        )}
                    </Card>

                    {isBrigade && (
                        <section className={styles.boost}>
                            <div className={styles.boostText}>
                                <span className={styles.boostIcon}><TrendingUp size={22} /></span>
                                <div>
                                    <h3>Повысьте свой рейтинг!</h3>
                                    <p>Заполните анкету, добавьте фото портфолио и пройдите верификацию документов, чтобы появляться в каталоге и получать больше заказов.</p>
                                </div>
                            </div>
                            <Button variant="accent" href="/profile/edit">Редактировать анкету</Button>
                        </section>
                    )}
                </div>

                <Card as="aside" title="Управление аккаунтом" className={styles.aside}>
                    <nav className={styles.links}>
                        {links.map((l) => (
                            <Link key={l.href} href={l.href} className={styles.link}>
                                <span>{l.icon}{l.label}</span>
                                <ChevronRight size={18} />
                            </Link>
                        ))}
                        <button type="button" className={cx(styles.link, styles.logout)} onClick={handleLogout}>
                            <span><LogOut size={20} />Выйти</span>
                        </button>
                    </nav>
                </Card>
            </div>
        </div>
    );
}
