'use client';

import React from 'react';
import Link from 'next/link';
import { useQuery } from '@tanstack/react-query';
import { ArrowRight } from 'lucide-react';
import { Button } from '@/components/Button';
import { Card, Kpi, KpiGrid, PageHeader, StatusPill, layout } from '@/components/ui';
import { adminApi } from '@/api/admin.api';
import { disputesApi } from '@/api/disputes.api';
import { formatCountdown, formatDateShort } from '@/utils/format';
import { NEGOTIATION_HOURS } from '@/components/DisputeView';
import styles from './admin.module.css';

export default function AdminDashboard() {
    const { data: brigades } = useQuery({ queryKey: ['admin', 'brigades', 'pending'], queryFn: () => adminApi.getPendingBrigades(0, 50) });
    const { data: disputes } = useQuery({ queryKey: ['disputes', 'admin'], queryFn: () => disputesApi.getAll(0, 100) });

    const all = disputes?.items ?? [];
    const open = all.filter((d) => !['RESOLVED', 'CLOSED'].includes(d.status));
    const moderating = open.filter((d) => d.status === 'MODERATING');
    const negotiating = open.filter((d) => d.status !== 'MODERATING');
    const resolved = all.filter((d) => d.status === 'RESOLVED');

    return (
        <div className="container">
            <PageHeader title="Обзор платформы" subtitle="Верификация бригад и разбор споров." />
            <KpiGrid>
                <Kpi label="Бригады на верификации" value={brigades?.total ?? 0} tone="warning" />
                <Kpi label="Споры у модератора" value={moderating.length} tone="danger" />
                <Kpi label="Споры на переговорах" value={negotiating.length} tone="info" />
                <Kpi label="Решено споров" value={resolved.length} tone="success" />
            </KpiGrid>

            <div className={layout.grid2}>
                <Card title="Требует решения" actions={<Link href="/admin/disputes" className={styles.more}>Все споры <ArrowRight size={14} /></Link>}>
                    {moderating.length === 0 ? (
                        <p className="text-secondary">Нет споров, ожидающих решения модератора.</p>
                    ) : (
                        <ul className={styles.list}>
                            {moderating.slice(0, 6).map((d) => (
                                <li key={d.id}>
                                    <Link href={`/admin/disputes/${d.id}`} className={styles.item}>
                                        <span>
                                            <b>{d.type === 'PAYMENT' ? 'Оплата' : 'Этап'}</b> · {d.description.slice(0, 80)}{d.description.length > 80 ? '…' : ''}
                                        </span>
                                        <StatusPill kind="dispute" status={d.status} size="sm" />
                                    </Link>
                                </li>
                            ))}
                        </ul>
                    )}
                </Card>

                <Card title="Переговоры (48 ч)">
                    {negotiating.length === 0 ? (
                        <p className="text-secondary">Нет споров на этапе переговоров.</p>
                    ) : (
                        <ul className={styles.list}>
                            {negotiating.slice(0, 6).map((d) => {
                                const left = formatCountdown(new Date(new Date(d.createdAt).getTime() + NEGOTIATION_HOURS * 3_600_000).toISOString());
                                return (
                                    <li key={d.id}>
                                        <Link href={`/admin/disputes/${d.id}`} className={styles.item}>
                                            <span>{d.description.slice(0, 80)}{d.description.length > 80 ? '…' : ''}</span>
                                            <span className="text-secondary tabular">{left ? `ещё ${left}` : 'срок вышел'}</span>
                                        </Link>
                                    </li>
                                );
                            })}
                        </ul>
                    )}
                </Card>
            </div>

            <Card title="Бригады на верификации" actions={<Button size="sm" variant="secondary" href="/admin/brigades">Открыть очередь</Button>}>
                {!brigades?.items.length ? (
                    <p className="text-secondary">Очередь пуста.</p>
                ) : (
                    <ul className={styles.list}>
                        {brigades.items.slice(0, 5).map((b) => (
                            <li key={b.id} className={styles.item}>
                                <span><b>{b.user.fullName}</b>{b.user.city ? ` · ${b.user.city}` : ''}</span>
                                <span className="text-secondary">с {formatDateShort(b.createdAt || new Date().toISOString())}</span>
                            </li>
                        ))}
                    </ul>
                )}
            </Card>
        </div>
    );
}
