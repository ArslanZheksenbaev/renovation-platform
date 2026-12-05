'use client';

import React, { useMemo, useState } from 'react';
import { useRouter } from 'next/navigation';
import { AlertTriangle, Bell, CheckCheck, ClipboardList, Info, MessageSquare, Sparkles, Star, Wallet } from 'lucide-react';
import { Button } from '@/components/Button';
import { Banner, Card, Chips, Empty, PageHeader, PageLoader, cx } from '@/components/ui';
import { useMarkAllNotificationsRead, useMarkNotificationRead, useNotifications } from '@/hooks/useNotifications';
import type { NotificationDto, NotifType } from '@/api/notifications.api';
import { formatDateShort } from '@/utils/format';
import styles from './notifications.module.css';

const TYPES: Record<NotifType, { label: string; icon: React.ReactNode; tone: string }> = {
    ORDER: { label: 'Заказы', icon: <ClipboardList size={18} />, tone: styles.primary },
    MILESTONE: { label: 'Этапы', icon: <CheckCheck size={18} />, tone: styles.success },
    PAYMENT: { label: 'Оплаты', icon: <Wallet size={18} />, tone: styles.warning },
    DISPUTE: { label: 'Споры', icon: <AlertTriangle size={18} />, tone: styles.danger },
    REVIEW: { label: 'Отзывы', icon: <Star size={18} />, tone: styles.accent },
    CHAT: { label: 'Сообщения', icon: <MessageSquare size={18} />, tone: styles.primary },
    DESIGN: { label: 'Дизайн', icon: <Sparkles size={18} />, tone: styles.primary },
    SYSTEM: { label: 'Системные', icon: <Info size={18} />, tone: styles.neutral },
};

type Filter = 'ALL' | 'UNREAD' | NotifType;

function dayLabel(iso: string): string {
    const d = new Date(iso);
    const today = new Date();
    const yesterday = new Date(Date.now() - 86_400_000);
    if (d.toDateString() === today.toDateString()) return 'Сегодня';
    if (d.toDateString() === yesterday.toDateString()) return 'Вчера';
    return formatDateShort(iso);
}

function time(iso: string): string {
    return new Intl.DateTimeFormat('ru-RU', { hour: '2-digit', minute: '2-digit' }).format(new Date(iso));
}

export default function NotificationsPage() {
    const router = useRouter();
    const [size, setSize] = useState(30);
    const [filter, setFilter] = useState<Filter>('ALL');
    const { data, isLoading, isError } = useNotifications(0, size);
    const markRead = useMarkNotificationRead();
    const markAll = useMarkAllNotificationsRead();

    const items = useMemo(() => (data?.items ?? []).filter((n) =>
        filter === 'ALL' ? true : filter === 'UNREAD' ? !n.isRead : n.type === filter), [data, filter]);
    const unread = (data?.items ?? []).filter((n) => !n.isRead).length;

    const groups = useMemo(() => {
        const map = new Map<string, NotificationDto[]>();
        items.forEach((n) => {
            const key = dayLabel(n.createdAt);
            map.set(key, [...(map.get(key) ?? []), n]);
        });
        return [...map.entries()];
    }, [items]);

    const open = (n: NotificationDto) => {
        if (!n.isRead) markRead.mutate(n.id);
        if (n.link) router.push(n.link);
    };

    return (
        <div className="container container-narrow">
            <PageHeader
                title="Уведомления"
                subtitle={unread ? `Непрочитанных: ${unread}` : 'Все уведомления прочитаны'}
                actions={unread > 0 && (
                    <Button variant="secondary" onClick={() => markAll.mutate()} isLoading={markAll.isPending} icon={<CheckCheck size={16} />}>
                        Прочитать все
                    </Button>
                )}
            />

            <Chips
                options={[
                    { value: 'ALL' as Filter, label: 'Все' },
                    { value: 'UNREAD' as Filter, label: `Непрочитанные${unread ? ` (${unread})` : ''}` },
                    ...(Object.keys(TYPES) as NotifType[]).map((t) => ({ value: t as Filter, label: TYPES[t].label })),
                ]}
                value={filter}
                onChange={setFilter}
            />

            {isLoading ? (
                <PageLoader />
            ) : isError ? (
                <Banner tone="danger">Не удалось загрузить уведомления.</Banner>
            ) : groups.length === 0 ? (
                <Card><Empty icon={<Bell size={26} />} title="Уведомлений нет" text="Здесь появятся события по заказам, этапам, оплатам и спорам." /></Card>
            ) : (
                groups.map(([day, list]) => (
                    <section key={day} className={styles.group}>
                        <h2 className={styles.day}>{day}</h2>
                        <Card flush>
                            {list.map((n) => {
                                const type = TYPES[n.type] ?? TYPES.SYSTEM;
                                return (
                                    <button key={n.id} type="button" className={cx(styles.item, !n.isRead && styles.unread)} onClick={() => open(n)}>
                                        <span className={cx(styles.icon, type.tone)}>{type.icon}</span>
                                        <span className={styles.text}>
                                            <span className={styles.title}>{n.title}</span>
                                            <span className={styles.body}>{n.body}</span>
                                        </span>
                                        <span className={styles.time}>{time(n.createdAt)}</span>
                                        {!n.isRead && <span className={styles.dot} aria-label="Не прочитано" />}
                                    </button>
                                );
                            })}
                        </Card>
                    </section>
                ))
            )}

            {data && data.total > size && (
                <div style={{ display: 'flex', justifyContent: 'center' }}>
                    <Button variant="secondary" onClick={() => setSize((s) => s + 30)}>Показать ещё</Button>
                </div>
            )}
        </div>
    );
}
