'use client';

import React, { useEffect, useRef, useState } from 'react';
import Link from 'next/link';
import { useParams, useRouter } from 'next/navigation';
import { ArrowLeft, CheckCircle2, Scale, Send } from 'lucide-react';
import { Button } from '@/components/Button';
import { Banner, Card, Checkbox, Empty, PageHeader, PageLoader, StatusPill, layout } from '@/components/ui';
import { useAcceptOrder, useOrder } from '@/hooks/useOrders';
import { useSplitProposals } from '@/hooks/useSplitProposals';
import { MilestoneSplitList, SplitProposalCard, SplitProposalForm } from '@/components/SplitProposal';
import { apiErrorCode, apiErrorMessage, MILESTONES_CHANGED_CODE } from '@/utils/splitPolicy';
import { formatDate, formatPrice } from '@/utils/format';
import { sortedMilestones } from '@/utils/orderInsights';
import styles from './accept.module.css';

export default function AcceptOrderPage() {
    const params = useParams();
    const router = useRouter();
    const orderId = params.id as string;

    const { data: order, isLoading, refetch } = useOrder(orderId);
    const { mutateAsync: acceptOrder, isPending } = useAcceptOrder();
    const { data: proposals } = useSplitProposals(orderId, order?.status === 'PENDING_BRIGADE');

    const [agree, setAgree] = useState(false);
    const [done, setDone] = useState<'accepted' | 'proposed' | null>(null);
    const [isProposing, setIsProposing] = useState(false);
    const proposalRef = useRef<HTMLDivElement>(null);
    // Форма открывается в левой колонке ниже критериев — без прокрутки кажется, что кнопка ничего не сделала
    useEffect(() => {
        if (isProposing) proposalRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }, [isProposing]);
    const [error, setError] = useState('');

    if (isLoading) return <PageLoader />;
    if (!order) return <div className="container"><Banner tone="danger">Заказ не найден.</Banner></div>;

    if (done) {
        return (
            <div className="container container-narrow">
                <Card>
                    <Empty
                        icon={done === 'accepted' ? <CheckCircle2 size={26} /> : <Send size={24} />}
                        title={done === 'accepted' ? 'Заказ принят' : 'Предложение отправлено'}
                        text={done === 'accepted'
                            ? 'Следующий шаг — договор: заказчик создаст его, вы вместе согласуете условия и подпишете SMS-кодом.'
                            : 'Заказчик получил вашу разбивку. Если он её примет, заказ сразу станет активным. Мы пришлём уведомление.'}
                        action={<Button href={done === 'accepted' ? `/orders/${orderId}/contract` : `/orders/${orderId}`}>
                            {done === 'accepted' ? 'Перейти к договору' : 'Вернуться к заказу'}
                        </Button>}
                    />
                </Card>
            </div>
        );
    }

    const milestones = sortedMilestones(order);
    const latest = proposals?.[0];
    const hasPending = latest?.status === 'PENDING' && !latest.stale;
    const waiting = order.status === 'PENDING_BRIGADE';

    const handleAccept = async () => {
        try {
            setError('');
            // Принимаем ровно ту разбивку, которую видим: если заказчик успел её изменить, бэкенд вернёт 409
            await acceptOrder({ orderId, milestonesRevision: order.milestonesRevision });
            setDone('accepted');
        } catch (err) {
            if (apiErrorCode(err) === MILESTONES_CHANGED_CODE) await refetch();
            setError(apiErrorMessage(err, 'Не удалось принять заказ. Попробуйте позже.'));
        }
    };

    return (
        <div className="container">
            <Link href={`/orders/${orderId}`} className={styles.back}><ArrowLeft size={16} /> К заказу</Link>
            <PageHeader
                title="Рассмотрение заказа"
                subtitle="Проверьте этапы, суммы и критерии приёмки. Если распределение денег не подходит — предложите свою разбивку."
                meta={<StatusPill kind="order" status={order.status} size="sm" />}
            />

            {!waiting && <Banner tone="neutral">Заказ уже не ждёт ответа бригады.</Banner>}
            {error && <Banner tone="danger">{error}</Banner>}

            <div className={layout.sidebar}>
                <div className={layout.stackLg}>
                    <Card title={order.title} subtitle={`${[order.city, order.address].filter(Boolean).join(', ')} · создан ${formatDate(order.createdAt)}`}>
                        {order.description && <p className="text-secondary">{order.description}</p>}
                        <div className={styles.row}>
                            <span className="text-secondary">Заказчик</span>
                            <span className={styles.strong}>{order.customerName}</span>
                        </div>
                        <div className={styles.row}>
                            <span className="text-secondary">Общая сумма</span>
                            <span className={styles.amount}>{formatPrice(order.totalAmount)}</span>
                        </div>
                    </Card>

                    <Card title="Оплата по этапам" icon={<Scale size={20} />}>
                        <MilestoneSplitList order={order} />
                    </Card>

                    <Card title="Критерии приёмки">
                        {milestones.map((m, i) => {
                            const criteria = (m.criteria ?? []).filter((c) => c.state === 'ACTIVE');
                            return (
                                <div key={m.id} className={styles.stage}>
                                    <span className={styles.strong}>{i + 1}. {m.title}</span>
                                    {criteria.length ? (
                                        <ul className={styles.criteria}>
                                            {criteria.map((c) => <li key={c.id}>{c.text}{c.photoRequired ? ' — нужно фото' : ''}</li>)}
                                        </ul>
                                    ) : <span className="text-secondary">Критерии не заданы</span>}
                                </div>
                            );
                        })}
                    </Card>

                    {latest && !isProposing && <SplitProposalCard order={order} proposal={latest} role="BRIGADE" />}
                    {isProposing && (
                        <div ref={proposalRef} style={{ scrollMarginTop: 80 }}>
                            <SplitProposalForm
                                order={order}
                                onDone={() => { setIsProposing(false); setDone('proposed'); }}
                                onCancel={() => setIsProposing(false)}
                            />
                        </div>
                    )}
                </div>

                <aside className={layout.sticky}>
                    <Card title="Ваше решение">
                        <ul className={styles.terms}>
                            <li>Заказчик платит за каждый принятый этап напрямую вам — платформа только фиксирует оплату.</li>
                            <li>Этап принимается по критериям; без ответа заказчика — автоматически через 48 часов.</li>
                            <li>Сдавать этапы можно после подписания договора обеими сторонами.</li>
                        </ul>
                        <Checkbox
                            label="Я ознакомился с этапами, суммами и критериями приёмки"
                            checked={agree}
                            onChange={(e) => setAgree(e.target.checked)}
                            disabled={!waiting}
                        />
                        {hasPending && <p className={styles.note}>Если принять заказ сейчас, ваше предложение по разбивке будет отозвано.</p>}
                        <Button fullWidth size="lg" onClick={handleAccept} isLoading={isPending} disabled={!agree || !waiting || isProposing}>
                            Принять заказ
                        </Button>
                        {waiting && milestones.length > 1 && !isProposing && (
                            <Button fullWidth variant="secondary" onClick={() => setIsProposing(true)} disabled={isPending}>
                                {hasPending ? 'Изменить предложение по разбивке' : 'Предложить другую разбивку'}
                            </Button>
                        )}
                        <Button fullWidth variant="ghost" onClick={() => router.push(`/orders/${orderId}/reject`)} disabled={isPending || !waiting}>
                            Отказаться от заказа
                        </Button>
                    </Card>
                </aside>
            </div>
        </div>
    );
}
