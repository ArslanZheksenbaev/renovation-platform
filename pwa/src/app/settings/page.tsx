'use client';

import React, { useEffect, useState } from 'react';
import { Bell, Cookie, Globe, Monitor, Moon, Sun } from 'lucide-react';
import Link from 'next/link';
import { Button } from '@/components/Button';
import { Badge, Banner, Card, PageHeader, cx } from '@/components/ui';
import { useThemeStore, type ThemeMode } from '@/store/theme';
import { useConsentStore } from '@/lib/analytics/consent';
import { ConsentSwitch } from '@/components/consent/CookieSettingsModal';
import { subscribeToPushNotifications } from '@/lib/push';
import styles from './settings.module.css';

const THEMES: { value: ThemeMode; label: string; icon: React.ReactNode }[] = [
    { value: 'light', label: 'Светлая', icon: <Sun size={18} /> },
    { value: 'dark', label: 'Тёмная', icon: <Moon size={18} /> },
    { value: 'system', label: 'Системная', icon: <Monitor size={18} /> },
];

type PushState = 'unsupported' | 'default' | 'granted' | 'denied';

export default function SettingsPage() {
    const { mode, setMode } = useThemeStore();
    const [push, setPush] = useState<PushState>('default');
    const [busy, setBusy] = useState(false);
    const consent = useConsentStore((s) => s.consent);
    const saveConsent = useConsentStore((s) => s.save);

    useEffect(() => {
        if (typeof window === 'undefined' || !('Notification' in window) || !('serviceWorker' in navigator)) setPush('unsupported');
        else setPush(Notification.permission as PushState);
    }, []);

    const enablePush = async () => {
        setBusy(true);
        await subscribeToPushNotifications();
        setPush(Notification.permission as PushState);
        setBusy(false);
    };

    return (
        <div className="container container-narrow">
            <PageHeader crumbs={[{ label: 'Профиль', href: '/profile' }, { label: 'Настройки' }]} title="Настройки" />

            <Card title="Уведомления" icon={<Bell size={20} />}>
                <div className={styles.row}>
                    <div>
                        <p className={styles.name}>Push-уведомления в браузере</p>
                        <p className="text-secondary">Новые заказы, сдача этапов, оплаты и сообщения в споре.</p>
                    </div>
                    {push === 'granted' ? <Badge tone="success">Включены</Badge>
                        : push === 'denied' ? <Badge tone="danger">Запрещены в браузере</Badge>
                            : push === 'unsupported' ? <Badge>Не поддерживаются</Badge>
                                : <Button size="sm" onClick={enablePush} isLoading={busy}>Включить</Button>}
                </div>
                {push === 'denied' && (
                    <Banner tone="info">Разрешите уведомления для этого сайта в настройках браузера и обновите страницу.</Banner>
                )}
                <div className={styles.row}>
                    <div>
                        <p className={styles.name}>Уведомления в приложении</p>
                        <p className="text-secondary">Все события по заказам всегда видны в колокольчике и в разделе «Уведомления».</p>
                    </div>
                    <Badge tone="success">Всегда включены</Badge>
                </div>
                <div className={styles.row}>
                    <div>
                        <p className={styles.name}>SMS</p>
                        <p className="text-secondary">Приходят только коды для подписи договора.</p>
                    </div>
                    <Badge>Только коды подписи</Badge>
                </div>
            </Card>

            <Card title="Тема оформления" icon={<Sun size={20} />}>
                <div className={styles.themes} role="radiogroup" aria-label="Тема оформления">
                    {THEMES.map((t) => (
                        <button
                            key={t.value}
                            type="button"
                            role="radio"
                            aria-checked={mode === t.value}
                            className={cx(styles.theme, mode === t.value && styles.themeOn)}
                            onClick={() => setMode(t.value)}
                        >
                            {t.icon}{t.label}
                        </button>
                    ))}
                </div>
            </Card>

            <Card title="Cookie и аналитика" icon={<Cookie size={20} />}>
                <div className={styles.row}>
                    <div>
                        <p className={styles.name}>Необходимые cookie</p>
                        <p className="text-secondary">Вход в аккаунт, тема, запоминание выбора. Отключить нельзя.</p>
                    </div>
                    <Badge tone="success">Всегда включены</Badge>
                </div>
                <div className={styles.row}>
                    <div>
                        <p className={styles.name}>Аналитические cookie (Google Analytics)</p>
                        <p className="text-secondary">
                            Обезличенная статистика посещений, только с вашего согласия. Подробнее — на странице <Link href="/cookies">«Cookie»</Link>.
                        </p>
                    </div>
                    <ConsentSwitch
                        checked={consent?.analytics === true}
                        onChange={saveConsent}
                        label="Аналитические cookie"
                    />
                </div>
            </Card>

            <Card title="Язык интерфейса" icon={<Globe size={20} />}>
                <div className={styles.themes}>
                    <button type="button" className={cx(styles.theme, styles.themeOn)} aria-pressed>Русский</button>
                    <button type="button" className={styles.theme} disabled title="Скоро">Қазақша <Badge size="sm">скоро</Badge></button>
                </div>
            </Card>
        </div>
    );
}
