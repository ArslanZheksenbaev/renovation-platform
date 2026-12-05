'use client';

import React, { useState } from 'react';
import Link from 'next/link';
import { ClipboardList, RefreshCw } from 'lucide-react';
import { Button } from '@/components/Button';
import { isNotVerifiedError, NotVerifiedBanner } from '@/components/NotVerifiedBanner';
import { Banner, Chips, Empty, PageHeader, PageLoader, StatusPill } from '@/components/ui';
import { useMyResponses } from '@/hooks/useResponses';
import { useAuthStore } from '@/store/auth';
import type { OrderResponse, OrderResponseStatus } from '@/types/order.types';
import { staleResponseAction } from '@/utils/orderInsights';
import { formatDateTime, formatPrice } from '@/utils/format';
import styles from '../feed/feed.module.css';

type Filter = 'ALL' | OrderResponseStatus;

const FILTERS: { value: Filter; label: string }[] = [
    { value: 'ALL', label: 'Все' },
    { value: 'PENDING', label: 'Ждут решения' },
    { value: 'SELECTED', label: 'Выбрана наша бригада' },
    { value: 'REJECTED', label: 'Отклонённые' },
    { value: 'WITHDRAWN', label: 'Отозванные' },
];

function ResponseRow({ r }: { r: OrderResponse }) {
    // После выбора заказ принадлежит бригаде и открывается как обычный; до этого — карточка из ленты
    const staleAction = r.stale && r.status === 'PENDING' ? staleResponseAction(r.orderId) : null;
    const href = r.status === 'SELECTED' ? `/orders/${r.orderId}` : `/feed/${r.orderId}`;
    return (
        <article className={styles.card}>
            <div className={styles.cardTop}>
                <div>
                    <Link href={href} className={styles.cardTitle}>{r.orderTitle}</Link>
                    <p className={styles.meta}>
                        {r.orderCity} · отклик {formatDateTime(r.createdAt)}
                        {r.updatedAt && r.updatedAt !== r.createdAt ? ` · обновлён ${formatDateTime(r.updatedAt)}` : ''}
                    </p>
                </div>
                <span className={styles.amount}>{formatPrice(r.orderTotalAmount)}</span>
            </div>
            <div className={styles.tags}>
                <StatusPill kind="response" status={r.status} size="sm" />
                {staleAction && <StatusPill kind="split" status="SUPERSEDED" size="sm" />}
                <span className={styles.meta}>{r.agreesWithCustomerSplit ? 'Согласие с разбивкой заказчика' : 'Своя разбивка'}</span>
                <Button size="sm" variant={staleAction ? 'primary' : 'secondary'} href={href}>
                    {r.status === 'SELECTED' ? 'К заказу' : staleAction ? staleAction.cta : 'Открыть'}
                </Button>
            </div>
            {staleAction && <span className={styles.reason}>{staleAction.text}</span>}
            {(r.status === 'REJECTED' || r.status === 'CLOSED') && r.decisionReason && (
                <span className={styles.reason}>Причина: {r.decisionReason}</span>
            )}
        </article>
    );
}

export default function MyResponsesPage() {
    const role = useAuthStore((s) => s.user?.role);
    const [filter, setFilter] = useState<Filter>('ALL');
    const { data, isLoading, isError, error, refetch } = useMyResponses();

    if (role && role !== 'BRIGADE') {
        return <div className="container"><Banner tone="neutral">Раздел доступен бригадам.</Banner></div>;
    }

    const all = data?.items ?? [];
    const items = filter === 'ALL' ? all : all.filter((r) => r.status === filter);

    return (
        <div className="container">
            <PageHeader
                title="Мои отклики"
                subtitle="Статусы откликов на опубликованные заказы."
                actions={<Button variant="secondary" href="/feed">Лента заказов</Button>}
            />
            {isError && isNotVerifiedError(error) ? (
                <NotVerifiedBanner />
            ) : (
                <>
                    <Chips options={FILTERS} value={filter} onChange={setFilter} />
                    {isLoading ? (
                        <PageLoader />
                    ) : isError ? (
                        <Banner
                            tone="danger"
                            title="Не удалось загрузить отклики"
                            action={<Button size="sm" variant="secondary" onClick={() => refetch()} icon={<RefreshCw size={14} />}>Повторить</Button>}
                        >
                            Проверьте соединение и попробуйте ещё раз.
                        </Banner>
                    ) : items.length === 0 ? (
                        <Empty
                            icon={<ClipboardList size={26} />}
                            title={all.length === 0 ? 'Вы ещё не откликались' : 'Нет откликов с таким статусом'}
                            action={all.length === 0 && <Button href="/feed">Открыть ленту заказов</Button>}
                        />
                    ) : (
                        <section className={styles.list}>
                            {items.map((r) => <ResponseRow key={r.id} r={r} />)}
                        </section>
                    )}
                </>
            )}
        </div>
    );
}
