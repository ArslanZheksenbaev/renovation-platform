'use client';

import React, { useState } from 'react';
import { useRouter } from 'next/navigation';
import { useQuery } from '@tanstack/react-query';
import { Scale } from 'lucide-react';
import { Banner, Card, Chips, Empty, PageHeader, PageLoader, StatusPill, Table } from '@/components/ui';
import { disputesApi } from '@/api/disputes.api';
import { formatCountdown, formatDateShort } from '@/utils/format';
import { NEGOTIATION_HOURS } from '@/components/DisputeView';

type Filter = 'ACTIVE' | 'RESOLVED' | 'ALL';

export default function DisputesPage() {
    const router = useRouter();
    const [filter, setFilter] = useState<Filter>('ACTIVE');
    const { data, isLoading, isError } = useQuery({ queryKey: ['disputes', 'mine'], queryFn: () => disputesApi.getAll(0, 100) });
    const all = data?.items ?? [];
    const items = all.filter((d) =>
        filter === 'ALL' ? true : filter === 'ACTIVE' ? !['RESOLVED', 'CLOSED'].includes(d.status) : ['RESOLVED', 'CLOSED'].includes(d.status));

    return (
        <div className="container">
            <PageHeader
                title="Споры"
                subtitle="Сначала стороны 48 часов договариваются в переписке, затем спор переходит к модератору."
            />
            <Chips
                options={[
                    { value: 'ACTIVE' as Filter, label: `Активные (${all.filter((d) => !['RESOLVED', 'CLOSED'].includes(d.status)).length})` },
                    { value: 'RESOLVED' as Filter, label: 'Решённые' },
                    { value: 'ALL' as Filter, label: 'Все' },
                ]}
                value={filter}
                onChange={setFilter}
            />
            {isLoading ? <PageLoader /> : isError ? (
                <Banner tone="danger">Не удалось загрузить споры.</Banner>
            ) : items.length === 0 ? (
                <Card><Empty icon={<Scale size={26} />} title="Споров нет" text="Спор можно открыть со страницы этапа, если работа или оплата вызывают вопросы." /></Card>
            ) : (
                <Card flush>
                    <Table clickable>
                        <thead>
                            <tr><th>Тип</th><th>Суть</th><th>Статус</th><th>Открыт</th><th>До модератора</th></tr>
                        </thead>
                        <tbody>
                            {items.map((d) => {
                                const left = ['OPEN', 'NEGOTIATING'].includes(d.status)
                                    ? formatCountdown(new Date(new Date(d.createdAt).getTime() + NEGOTIATION_HOURS * 3_600_000).toISOString())
                                    : null;
                                return (
                                    <tr key={d.id} onClick={() => router.push(`/disputes/${d.id}`)}>
                                        <td>{d.type === 'PAYMENT' ? 'По оплате' : 'По этапу'}</td>
                                        <td style={{ maxWidth: 420 }}><span style={{ display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden' }}>{d.description}</span></td>
                                        <td><StatusPill kind="dispute" status={d.status} size="sm" /></td>
                                        <td className="tabular">{formatDateShort(d.createdAt)}</td>
                                        <td className="tabular text-secondary">{left ?? '—'}</td>
                                    </tr>
                                );
                            })}
                        </tbody>
                    </Table>
                </Card>
            )}
        </div>
    );
}
