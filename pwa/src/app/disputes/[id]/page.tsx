'use client';

import React from 'react';
import { useParams } from 'next/navigation';
import { useQuery } from '@tanstack/react-query';
import { Banner, PageHeader, PageLoader, layout } from '@/components/ui';
import { DisputeChat, DisputeSummary } from '@/components/DisputeView';
import { MilestoneJournal } from '@/components/MilestoneJournal';
import { disputesApi } from '@/api/disputes.api';
import { useOrder } from '@/hooks/useOrders';

export default function DisputePage() {
    const params = useParams();
    const id = params.id as string;
    const { data: dispute, isLoading, isError } = useQuery({ queryKey: ['disputes', id], queryFn: () => disputesApi.getById(id) });
    const { data: order } = useOrder(dispute?.orderId ?? null);
    const milestone = order?.milestones?.find((m) => m.id === dispute?.milestoneId);

    if (isLoading) return <PageLoader />;
    if (isError || !dispute) return <div className="container"><Banner tone="danger">Спор не найден или нет доступа.</Banner></div>;

    return (
        <div className="container">
            <PageHeader crumbs={[{ label: 'Споры', href: '/disputes' }, { label: milestone?.title ?? 'Спор' }]} title="" />
            <div className={layout.sidebar}>
                <div className={layout.stackLg}>
                    <DisputeSummary dispute={dispute} order={order} milestone={milestone} />
                    <DisputeChat dispute={dispute} />
                </div>
                <aside className={layout.sticky}>
                    <MilestoneJournal orderId={dispute.orderId} milestoneId={dispute.milestoneId} />
                </aside>
            </div>
        </div>
    );
}
