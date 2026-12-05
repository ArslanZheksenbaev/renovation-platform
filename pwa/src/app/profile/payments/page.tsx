'use client';

import React, { useState } from 'react';
import Link from 'next/link';
import { Receipt, RefreshCw, Wallet } from 'lucide-react';
import { Button } from '@/components/Button';
import { Banner, Card, Chips, Empty, Kpi, KpiGrid, PageHeader, PageLoader, StatusPill, Table, layout } from '@/components/ui';
import { paymentsApi } from '@/api/payments.api';
import { useMyPayments } from '@/hooks/usePayments';
import { useAuthStore } from '@/store/auth';
import { formatDateShort, formatPrice } from '@/utils/format';
import { PAYMENT_METHOD_LABELS, type PaymentStatus, type StagePayment } from '@/types/payment.types';

const FILTERS: { value: PaymentStatus | 'ALL'; label: string }[] = [
    { value: 'ALL', label: 'Все' },
    { value: 'DUE', label: 'К оплате' },
    { value: 'MARKED_PAID', label: 'Ждут подтверждения' },
    { value: 'CONFIRMED', label: 'Получено' },
    { value: 'DISPUTED', label: 'Спор' },
];

const PAGE_SIZE = 20;
const CONFIRMED_BY: Record<string, string> = { BRIGADE: 'Бригадой', AUTO: 'Автоматически', ADMIN: 'Администратором', MIGRATION: 'Перенос' };

/** История оплат по этапам с чеками */
export default function PaymentsHistoryPage() {
    const { user } = useAuthStore();
    const isCustomer = user?.role === 'CUSTOMER';
    const [page, setPage] = useState(0);
    const [filter, setFilter] = useState<PaymentStatus | 'ALL'>('ALL');
    const { data, isLoading, isError, refetch } = useMyPayments(page);
    const all = data?.items ?? [];
    const items = all.filter((p) => filter === 'ALL' || p.status === filter);
    const hasNext = data ? (page + 1) * PAGE_SIZE < data.total : false;
    const sum = (s: PaymentStatus) => all.filter((p) => p.status === s).reduce((n, p) => n + p.amount, 0);

    const openReceipt = async (p: StagePayment) => {
        try {
            const url = await paymentsApi.getReceiptUrl(p.orderId, p.milestoneId);
            window.open(url, '_blank', 'noopener,noreferrer');
        } catch {
            // ссылка недоступна
        }
    };

    return (
        <div className="container">
            <PageHeader
                title={isCustomer ? 'Оплаты' : 'Оплаты от заказчиков'}
                subtitle={isCustomer
                    ? 'Вы оплачиваете принятые этапы напрямую бригадам. Здесь — история отметок и чеков.'
                    : 'Заказчики переводят оплату напрямую вам. Подтверждайте получение, чтобы этап закрылся.'}
            />
            <KpiGrid>
                <Kpi label={isCustomer ? 'Оплачено' : 'Получено'} value={formatPrice(sum('CONFIRMED'))} tone="success" />
                <Kpi label="Ждут подтверждения" value={formatPrice(sum('MARKED_PAID'))} tone="info" />
                <Kpi label="К оплате" value={formatPrice(sum('DUE'))} tone="warning" />
                <Kpi label="В споре" value={formatPrice(sum('DISPUTED'))} tone="danger" />
            </KpiGrid>

            <Chips options={FILTERS} value={filter} onChange={setFilter} />

            {isLoading ? (
                <PageLoader />
            ) : isError ? (
                <Banner tone="danger" title="Не удалось загрузить оплаты"
                    action={<Button size="sm" variant="secondary" onClick={() => refetch()} icon={<RefreshCw size={14} />}>Повторить</Button>} />
            ) : items.length === 0 ? (
                <Card><Empty icon={<Wallet size={26} />} title="Оплат пока нет" text="Оплата появляется, когда заказчик принимает этап." /></Card>
            ) : (
                <Card flush>
                    <Table>
                        <thead>
                            <tr>
                                <th>Дата</th>
                                <th>Заказ и этап</th>
                                <th className={layout.num}>Сумма</th>
                                <th>Способ</th>
                                <th>Статус</th>
                                <th>Подтверждено</th>
                                <th>Чек</th>
                            </tr>
                        </thead>
                        <tbody>
                            {items.map((p) => (
                                <tr key={p.id}>
                                    <td className="tabular">{formatDateShort(p.confirmedAt ?? p.markedPaidAt ?? p.dueAt ?? new Date().toISOString())}</td>
                                    <td>
                                        <Link href={`/orders/${p.orderId}/milestones/${p.milestoneId}`} style={{ fontWeight: 600 }}>
                                            Этап {p.milestoneSortOrder + 1}. {p.milestoneTitle}
                                        </Link>
                                    </td>
                                    <td className={layout.num} style={{ fontWeight: 600 }}>{formatPrice(p.amount)}</td>
                                    <td>{p.method ? PAYMENT_METHOD_LABELS[p.method] : '—'}</td>
                                    <td><StatusPill kind="payment" status={p.status} size="sm" /></td>
                                    <td className="text-secondary">{p.confirmedBy ? CONFIRMED_BY[p.confirmedBy] : '—'}</td>
                                    <td>
                                        {p.hasReceipt
                                            ? <Button size="sm" variant="ghost" onClick={() => openReceipt(p)} icon={<Receipt size={14} />}>Открыть</Button>
                                            : <span className="text-muted">—</span>}
                                    </td>
                                </tr>
                            ))}
                        </tbody>
                    </Table>
                </Card>
            )}

            {(page > 0 || hasNext) && (
                <div style={{ display: 'flex', gap: 8, justifyContent: 'center' }}>
                    <Button variant="secondary" onClick={() => setPage((p) => p - 1)} disabled={page === 0}>Назад</Button>
                    <Button variant="secondary" onClick={() => setPage((p) => p + 1)} disabled={!hasNext}>Дальше</Button>
                </div>
            )}
        </div>
    );
}
