'use client';

import React, { useState } from 'react';
import { useRouter } from 'next/navigation';
import { useQuery } from '@tanstack/react-query';
import { Scale } from 'lucide-react';
import { Banner, Card, Chips, Empty, PageHeader, PageLoader, StatusPill, Table } from '@/components/ui';
import { disputesApi } from '@/api/disputes.api';
import { formatDateShort } from '@/utils/format';
import type { DisputeStatus, DisputeType } from '@/types/order.types';
import { useNow } from '@/hooks/useNow';

type Filter = 'ACTIVE' | DisputeStatus | 'ALL';

export default function AdminDisputesPage() {
    const router = useRouter();
    const now = useNow();
    const [filter, setFilter] = useState<Filter>('ACTIVE');
    const [type, setType] = useState<DisputeType | 'ALL'>('ALL');
    const { data, isLoading, isError } = useQuery({ queryKey: ['disputes', 'admin'], queryFn: () => disputesApi.getAll(0, 200) });
    const items = (data?.items ?? [])
        .filter((d) => filter === 'ALL' ? true : filter === 'ACTIVE' ? !['RESOLVED', 'CLOSED'].includes(d.status) : d.status === filter)
        .filter((d) => type === 'ALL' || d.type === type)
        .sort((a, b) => (a.status === 'MODERATING' ? -1 : 0) - (b.status === 'MODERATING' ? -1 : 0) || +new Date(a.createdAt) - +new Date(b.createdAt));
    const waitDays = (iso: string) => Math.floor((now - new Date(iso).getTime()) / 86_400_000);

    return (
        <div className="container">
            <PageHeader title="Споры" subtitle="Споры у модератора — сверху. Решение с обоснованием видят обе стороны." />
            <div style={{ display: 'flex', justifyContent: 'space-between', gap: 16, flexWrap: 'wrap' }}>
                <Chips
                    options={[
                        { value: 'ACTIVE' as Filter, label: 'Активные' },
                        { value: 'MODERATING' as Filter, label: 'У модератора' },
                        { value: 'NEGOTIATING' as Filter, label: 'Переговоры' },
                        { value: 'RESOLVED' as Filter, label: 'Решённые' },
                        { value: 'ALL' as Filter, label: 'Все' },
                    ]}
                    value={filter}
                    onChange={setFilter}
                />
                <Chips
                    options={[{ value: 'ALL' as const, label: 'Все типы' }, { value: 'MILESTONE' as const, label: 'По этапу' }, { value: 'PAYMENT' as const, label: 'По оплате' }]}
                    value={type}
                    onChange={setType}
                />
            </div>
            {isLoading ? <PageLoader /> : isError ? (
                <Banner tone="danger">Не удалось загрузить споры.</Banner>
            ) : items.length === 0 ? (
                <Card><Empty icon={<Scale size={26} />} title="Нет споров" text="Все клиенты довольны!" /></Card>
            ) : (
                <Card flush>
                    <Table clickable>
                        <thead>
                            <tr><th>№</th><th>Тип</th><th>Суть</th><th>Открыл</th><th>Статус</th><th>Открыт</th><th>Ждёт</th></tr>
                        </thead>
                        <tbody>
                            {items.map((d) => (
                                <tr key={d.id} onClick={() => router.push(`/admin/disputes/${d.id}`)}>
                                    <td className="mono">{d.id.slice(0, 8).toUpperCase()}</td>
                                    <td>{d.type === 'PAYMENT' ? 'Оплата' : 'Этап'}</td>
                                    <td style={{ maxWidth: 360 }}><span style={{ display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden' }}>{d.description}</span></td>
                                    <td>{d.raisedByName ?? '—'}</td>
                                    <td><StatusPill kind="dispute" status={d.status} size="sm" /></td>
                                    <td className="tabular">{formatDateShort(d.createdAt)}</td>
                                    <td className="tabular text-secondary">{['RESOLVED', 'CLOSED'].includes(d.status) ? '—' : `${waitDays(d.createdAt)} дн.`}</td>
                                </tr>
                            ))}
                        </tbody>
                    </Table>
                </Card>
            )}
        </div>
    );
}
