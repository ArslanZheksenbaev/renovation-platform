'use client';

import React, { Suspense, useMemo, useState } from 'react';
import Link from 'next/link';
import { useRouter, useSearchParams } from 'next/navigation';
import { useQueries } from '@tanstack/react-query';
import { ArrowRight, ClipboardList, Clock, MessageSquare, Plus, RefreshCw, Search } from 'lucide-react';
import { Button } from '@/components/Button';
import { OrderCardSkeleton } from '@/components/Skeleton';
import { Avatar } from '@/components/Avatar';
import { Banner, Chips, Empty, Kpi, KpiGrid, PageHeader, Progress, StatusPill } from '@/components/ui';
import { contractsApi } from '@/api/contracts.api';
import { ordersApi } from '@/api/orders.api';
import { splitApi } from '@/api/split.api';
import { contractKeys } from '@/hooks/useContracts';
import { orderKeys, useOrders } from '@/hooks/useOrders';
import { splitKeys } from '@/hooks/useSplitProposals';
import { useMyPayments } from '@/hooks/usePayments';
import { useAuthStore } from '@/store/auth';
import { formatDate, formatPrice } from '@/utils/format';
import { nextAction, orderProgress, type NextAction, type NextActionContext } from '@/utils/orderInsights';
import type { Order, OrderStatus } from '@/types/order.types';
import type { StagePayment } from '@/types/payment.types';
import styles from './orders.module.css';

type ListOrder = Pick<Order, 'id' | 'title' | 'city' | 'totalAmount' | 'status' | 'customerName' | 'brigadeName' | 'createdAt' | 'responsesCount' | 'publicationExpiresAt' | 'unreadMessages'>;

const LIVE: OrderStatus[] = ['ACTIVE', 'IN_PROGRESS', 'DISPUTED', 'COMPLETED'];

type Filter = 'ALL' | OrderStatus | 'NEW' | 'WORK' | 'ARCHIVE';

const CUSTOMER_FILTERS: { value: Filter; label: string; match: (s: OrderStatus) => boolean }[] = [
    { value: 'ALL', label: 'Все', match: () => true },
    { value: 'IN_PROGRESS', label: 'В работе', match: (s) => s === 'IN_PROGRESS' || s === 'ACTIVE' },
    { value: 'PUBLISHED', label: 'Опубликованные', match: (s) => s === 'PUBLISHED' },
    { value: 'PENDING_BRIGADE', label: 'Ждут бригаду', match: (s) => s === 'PENDING_BRIGADE' },
    { value: 'DISPUTED', label: 'Споры', match: (s) => s === 'DISPUTED' },
    { value: 'DRAFT', label: 'Черновики', match: (s) => s === 'DRAFT' },
    { value: 'COMPLETED', label: 'Завершённые', match: (s) => s === 'COMPLETED' },
    { value: 'CANCELLED', label: 'Отменённые', match: (s) => s === 'CANCELLED' },
];

const BRIGADE_FILTERS: typeof CUSTOMER_FILTERS = [
    { value: 'NEW', label: 'Новые предложения', match: (s) => s === 'PENDING_BRIGADE' },
    { value: 'WORK', label: 'В работе', match: (s) => s === 'ACTIVE' || s === 'IN_PROGRESS' || s === 'DISPUTED' },
    { value: 'ARCHIVE', label: 'Архив', match: (s) => s === 'COMPLETED' || s === 'CANCELLED' },
    { value: 'ALL', label: 'Все', match: () => true },
];

const ACTION_TONE: Record<NextAction['tone'], string> = {
    info: styles.actionInfo,
    warning: styles.actionWarning,
    danger: styles.actionDanger,
    success: styles.actionSuccess,
    neutral: styles.actionNeutral,
};

function OrderCard({ order, detail, payments, role, ctx }: { order: ListOrder; detail?: Order; payments: StagePayment[]; role?: string; ctx?: NextActionContext }) {
    const action = nextAction(detail ?? order, role, payments, ctx);
    const progress = detail ? orderProgress(detail, payments) : null;
    const counterpart = role === 'BRIGADE' ? order.customerName : order.brigadeName;
    const hasDispute = detail?.milestones?.some((m) => m.status === 'DISPUTED');

    return (
        <article className={styles.card}>
            <div className={styles.cardTop}>
                <div className={styles.cardMain}>
                    <div className={styles.cardMeta}>
                        <span className="mono text-secondary">№ {order.id.slice(0, 8).toUpperCase()}</span>
                        <StatusPill kind="order" status={order.status} size="sm" />
                        {hasDispute && order.status !== 'DISPUTED' && <StatusPill kind="milestone" status="DISPUTED" size="sm" />}
                        {(order.unreadMessages ?? 0) > 0 && (
                            <Link href={`/orders/${order.id}/chat`} className={styles.unreadChip}>
                                <MessageSquare size={12} /> {order.unreadMessages}
                            </Link>
                        )}
                    </div>
                    <Link href={`/orders/${order.id}`} className={styles.cardTitle}>{order.title}</Link>
                    <p className={styles.cardSub}>
                        {order.city} · создан {formatDate(order.createdAt)}
                        {order.status === 'PUBLISHED' && role === 'CUSTOMER' && ` · откликов: ${order.responsesCount ?? 0}`}
                    </p>
                </div>
                <div className={styles.cardSide}>
                    <span className={styles.amount}>{formatPrice(order.totalAmount)}</span>
                    {counterpart ? (
                        <span className={styles.party}>
                            <Avatar name={counterpart} size="sm" />
                            {role === 'BRIGADE' ? 'Заказчик: ' : ''}{counterpart}
                        </span>
                    ) : (
                        <span className={styles.partyMuted}>{order.status === 'PUBLISHED' ? 'Ждём откликов бригад' : 'Бригада не назначена'}</span>
                    )}
                </div>
            </div>

            {progress && progress.total > 0 && (
                <div className={styles.progress}>
                    <Progress
                        label={`Принято ${progress.accepted} из ${progress.total} этапов`}
                        value={(progress.accepted / progress.total) * 100}
                    />
                    <Progress
                        label={`Оплачено ${formatPrice(progress.paid)} из ${formatPrice(progress.amount)}`}
                        value={progress.amount ? (progress.paid / progress.amount) * 100 : 0}
                        color="primary"
                    />
                </div>
            )}

            {action && (
                <div className={`${styles.action} ${ACTION_TONE[action.tone]}`}>
                    <span className={styles.actionText}>
                        {action.tone === 'info' && <Clock size={16} />}
                        {action.text}
                    </span>
                    <Button href={action.href} size="sm" variant={action.tone === 'neutral' ? 'secondary' : 'primary'}>
                        {action.cta ?? 'Открыть'} <ArrowRight size={14} />
                    </Button>
                </div>
            )}
        </article>
    );
}

function OrdersContent() {
    const router = useRouter();
    const params = useSearchParams();
    const { user } = useAuthStore();
    const role = user?.role;
    const isCustomer = role === 'CUSTOMER';
    const filters = isCustomer ? CUSTOMER_FILTERS : BRIGADE_FILTERS;

    const [filter, setFilter] = useState<Filter>(isCustomer ? 'ALL' : 'NEW');
    const [query, setQuery] = useState(params.get('q') ?? '');
    const [sort, setSort] = useState<'new' | 'amount'>('new');

    const { data, isLoading, isError, refetch } = useOrders({ size: 100 });
    const { data: myPayments } = useMyPayments(0);
    const orders = useMemo(() => (data?.items ?? []) as ListOrder[], [data]);

    // Детали заказов в работе: этапы нужны для прогресса и подсказки «что дальше»
    const liveIds = orders.filter((o) => LIVE.includes(o.status)).slice(0, 30).map((o) => o.id);
    const details = useQueries({
        queries: liveIds.map((id) => ({
            queryKey: orderKeys.detail(id),
            queryFn: () => ordersApi.getById(id),
            staleTime: 30_000,
        })),
    });
    const detailById = new Map<string, Order>();
    details.forEach((q) => q.data && detailById.set(q.data.id, q.data));

    // Подсказка «что дальше» зависит от договора (ACTIVE) и предложенной разбивки (PENDING_BRIGADE)
    const activeIds = orders.filter((o) => o.status === 'ACTIVE').slice(0, 30).map((o) => o.id);
    const pendingIds = orders.filter((o) => o.status === 'PENDING_BRIGADE').slice(0, 30).map((o) => o.id);
    const contractQueries = useQueries({
        queries: activeIds.map((id) => ({ queryKey: contractKeys.byOrder(id), queryFn: () => contractsApi.list(id), staleTime: 30_000 })),
    });
    const proposalQueries = useQueries({
        queries: pendingIds.map((id) => ({ queryKey: splitKeys.list(id), queryFn: () => splitApi.list(id), staleTime: 15_000 })),
    });
    const ctxById = new Map<string, NextActionContext>();
    activeIds.forEach((id, i) => {
        const list = contractQueries[i]?.data;
        if (list) ctxById.set(id, { contractStatus: list[0]?.status ?? null });
    });
    pendingIds.forEach((id, i) => {
        const latest = proposalQueries[i]?.data?.[0];
        ctxById.set(id, { pendingProposal: latest?.status === 'PENDING' && !latest.stale });
    });

    const paymentsByOrder = useMemo(() => {
        const map = new Map<string, StagePayment[]>();
        (myPayments?.items ?? []).forEach((p) => map.set(p.orderId, [...(map.get(p.orderId) ?? []), p]));
        return map;
    }, [myPayments]);

    const counts = Object.fromEntries(filters.map((f) => [f.value, orders.filter((o) => f.match(o.status)).length]));
    // Роль приходит после первого рендера: фильтр бригады «NEW» у заказчика не существует — показываем первый доступный
    const current = filters.find((f) => f.value === filter) ?? filters[0];
    const visible = orders
        .filter((o) => current.match(o.status))
        .filter((o) => !query || o.title.toLowerCase().includes(query.toLowerCase()) || o.city?.toLowerCase().includes(query.toLowerCase()))
        .sort((a, b) => sort === 'amount' ? b.totalAmount - a.totalAmount : +new Date(b.createdAt) - +new Date(a.createdAt));

    // KPI
    const allPayments = myPayments?.items ?? [];
    const inReview = [...detailById.values()].reduce((n, o) => n + (o.milestones ?? []).filter((m) => m.status === 'SUBMITTED').length, 0);
    const dueSum = allPayments.filter((p) => p.status === 'DUE').reduce((s, p) => s + p.amount, 0);
    const markedSum = allPayments.filter((p) => p.status === 'MARKED_PAID').reduce((s, p) => s + p.amount, 0);
    const activeCount = orders.filter((o) => ['ACTIVE', 'IN_PROGRESS', 'DISPUTED'].includes(o.status)).length;
    const disputes = orders.filter((o) => o.status === 'DISPUTED').length;

    return (
        <div className="container">
            <PageHeader
                title={isCustomer ? 'Мои заказы' : 'Заказы бригады'}
                subtitle={isCustomer
                    ? 'Контролируйте этапы, подписывайте договоры и фиксируйте прямые оплаты.'
                    : 'Новые предложения, этапы в работе и подтверждение оплат.'}
                actions={isCustomer && (
                    <Button variant="accent" href="/orders/new" icon={<Plus size={18} />}>Создать заказ</Button>
                )}
            />

            <KpiGrid>
                <Kpi label="Активные заказы" value={activeCount} />
                {isCustomer ? (
                    <Kpi label="На проверке" value={`${inReview} ${inReview === 1 ? 'этап' : 'этапа'}`} tone="info" />
                ) : (
                    <Kpi label="Новые предложения" value={counts.NEW ?? 0} tone="info" />
                )}
                {isCustomer ? (
                    <Kpi label="К оплате" value={formatPrice(dueSum)} tone="warning" />
                ) : (
                    <Kpi label="Ждут подтверждения оплаты" value={formatPrice(markedSum)} tone="warning" />
                )}
                <Kpi label="Открытые споры" value={disputes} tone="danger" />
            </KpiGrid>

            <section className={styles.toolbar}>
                <Chips
                    options={filters.map((f) => ({ value: f.value, label: `${f.label}${counts[f.value] ? ` (${counts[f.value]})` : ''}` }))}
                    value={current.value}
                    onChange={setFilter}
                />
                <div className={styles.toolbarRight}>
                    <label className={styles.search}>
                        <Search size={16} />
                        <input
                            type="search"
                            placeholder="Поиск по названию или городу"
                            value={query}
                            onChange={(e) => setQuery(e.target.value)}
                        />
                    </label>
                    <select className={styles.select} value={sort} onChange={(e) => setSort(e.target.value as 'new' | 'amount')} aria-label="Сортировка">
                        <option value="new">Сначала новые</option>
                        <option value="amount">По сумме (убыв.)</option>
                    </select>
                </div>
            </section>

            <section className={styles.list}>
                {isLoading ? (
                    [0, 1, 2].map((i) => <OrderCardSkeleton key={i} />)
                ) : isError ? (
                    <Banner
                        tone="danger"
                        title="Не удалось загрузить заказы"
                        action={<Button size="sm" variant="secondary" onClick={() => refetch()} icon={<RefreshCw size={14} />}>Повторить</Button>}
                    >
                        Проверьте соединение и попробуйте ещё раз.
                    </Banner>
                ) : visible.length === 0 ? (
                    <div className={styles.emptyCard}>
                        <Empty
                            icon={<ClipboardList size={26} />}
                            title={orders.length === 0 ? 'Нет заказов' : 'Ничего не найдено'}
                            text={orders.length === 0
                                ? isCustomer
                                    ? 'Создайте первый заказ: разделите работы на этапы и выберите бригаду.'
                                    : 'Когда заказчик назначит вам заказ, он появится здесь.'
                                : 'Измените фильтр или поисковый запрос.'}
                            action={orders.length === 0 && (isCustomer
                                ? <Button variant="accent" href="/orders/new" icon={<Plus size={18} />}>Создать первый заказ</Button>
                                : <Button variant="secondary" onClick={() => router.push('/profile/edit')}>Заполнить профиль</Button>)}
                        />
                    </div>
                ) : (
                    visible.map((o) => (
                        <OrderCard
                            key={o.id}
                            order={o}
                            detail={detailById.get(o.id)}
                            payments={paymentsByOrder.get(o.id) ?? []}
                            ctx={ctxById.get(o.id)}
                            role={role}
                        />
                    ))
                )}
            </section>
        </div>
    );
}

export default function OrdersListPage() {
    return (
        <Suspense>
            <OrdersContent />
        </Suspense>
    );
}
