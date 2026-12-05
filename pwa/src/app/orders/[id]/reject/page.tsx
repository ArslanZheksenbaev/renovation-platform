'use client';

import React, { useState } from 'react';
import { useParams, useRouter } from 'next/navigation';
import { XCircle } from 'lucide-react';
import { Button } from '@/components/Button';
import { Banner, Card, Empty, PageHeader, PageLoader, Textarea } from '@/components/ui';
import { useOrder, useRejectOrder } from '@/hooks/useOrders';
import { formatPrice } from '@/utils/format';

export default function RejectOrderPage() {
    const params = useParams();
    const router = useRouter();
    const orderId = params.id as string;
    const { data: order, isLoading } = useOrder(orderId);
    const { mutateAsync: rejectOrder, isPending } = useRejectOrder();
    const [reason, setReason] = useState('');
    const [isDone, setIsDone] = useState(false);
    const [error, setError] = useState('');

    const handleReject = async () => {
        try {
            setError('');
            await rejectOrder({ orderId, reason: reason.trim() || undefined });
            setIsDone(true);
        } catch (err) {
            const e = err as { response?: { data?: { message?: string } } };
            setError(e?.response?.data?.message || 'Не удалось отклонить заказ. Попробуйте позже.');
        }
    };

    if (isLoading) return <PageLoader />;

    if (isDone) {
        return (
            <div className="container container-narrow">
                <Card>
                    <Empty
                        icon={<XCircle size={26} />}
                        title="Заказ отклонён"
                        text="Заказчик получит уведомление и сможет выбрать другую бригаду."
                        action={<Button href="/orders">К заказам</Button>}
                    />
                </Card>
            </div>
        );
    }

    return (
        <div className="container container-narrow">
            <PageHeader
                crumbs={[{ label: 'Заказы', href: '/orders' }, { label: order?.title ?? 'Заказ', href: `/orders/${orderId}` }]}
                title="Отказаться от заказа?"
                subtitle={order ? `«${order.title}» на ${formatPrice(order.totalAmount)}. Если вас не устраивает только распределение денег по этапам, лучше предложите свою разбивку.` : undefined}
            />
            <Card>
                <Textarea
                    label="Причина (необязательно)"
                    rows={4}
                    maxLength={1000}
                    value={reason}
                    onChange={(e) => setReason(e.target.value)}
                    placeholder="Например: не подходят сроки или объём работ"
                    hint="Причина поможет заказчику скорректировать заказ."
                />
                {error && <Banner tone="danger">{error}</Banner>}
                <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                    <Button variant="danger" onClick={handleReject} isLoading={isPending}>Отклонить заказ</Button>
                    <Button variant="secondary" href={`/orders/${orderId}/accept`} disabled={isPending}>Предложить свою разбивку</Button>
                    <Button variant="ghost" onClick={() => router.back()} disabled={isPending}>Назад</Button>
                </div>
            </Card>
        </div>
    );
}
