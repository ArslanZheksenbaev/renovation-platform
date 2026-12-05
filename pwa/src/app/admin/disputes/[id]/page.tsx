'use client';

import React, { useState } from 'react';
import { useParams } from 'next/navigation';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Shield } from 'lucide-react';
import { Button } from '@/components/Button';
import { Modal } from '@/components/Modal';
import { Banner, Card, Input, PageHeader, PageLoader, Textarea, cx } from '@/components/ui';
import { DisputeChat, DisputeSummary } from '@/components/DisputeView';
import { MilestoneJournal } from '@/components/MilestoneJournal';
import { disputesApi } from '@/api/disputes.api';
import { useOrder } from '@/hooks/useOrders';
import { formatPrice } from '@/utils/format';
import type { DisputeOutcome } from '@/types/order.types';
import styles from '../../admin.module.css';

const MILESTONE_OPTIONS: { value: DisputeOutcome; label: string; hint: string }[] = [
    { value: 'ACCEPTED', label: 'Принять этап', hint: 'Этап принимается, оплата становится к оплате в полной сумме.' },
    { value: 'PARTIAL', label: 'Принять частично', hint: 'Этап принимается со сниженной суммой к оплате.' },
    { value: 'REWORK_REQUIRED', label: 'Требуется доработка', hint: 'Бригада исправляет этап до указанного срока.' },
];
const PAYMENT_OPTIONS: { value: DisputeOutcome; label: string; hint: string }[] = [
    { value: 'PAYMENT_RECEIVED', label: 'Оплата получена', hint: 'Оплата этапа подтверждается.' },
    { value: 'PAYMENT_NOT_RECEIVED', label: 'Оплата не получена', hint: 'Этап снова «К оплате», заказчик должен оплатить.' },
];

export default function AdminDisputePage() {
    const params = useParams();
    const id = params.id as string;
    const queryClient = useQueryClient();
    const { data: dispute, isLoading, isError } = useQuery({ queryKey: ['disputes', id], queryFn: () => disputesApi.getById(id) });
    const { data: order } = useOrder(dispute?.orderId ?? null);
    const milestone = order?.milestones?.find((m) => m.id === dispute?.milestoneId);

    const [outcome, setOutcome] = useState<DisputeOutcome | ''>('');
    const [notes, setNotes] = useState('');
    const [partial, setPartial] = useState('');
    const [reworkDate, setReworkDate] = useState('');
    const [confirm, setConfirm] = useState(false);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');

    if (isLoading) return <PageLoader />;
    if (isError || !dispute) return <div className="container"><Banner tone="danger">Спор не найден.</Banner></div>;

    const isPayment = dispute.type === 'PAYMENT';
    const options = isPayment ? PAYMENT_OPTIONS : MILESTONE_OPTIONS;
    const resolved = ['RESOLVED', 'CLOSED'].includes(dispute.status);

    const validate = (): string | null => {
        if (!outcome) return 'Выберите решение.';
        if (!notes.trim()) return 'Обоснование обязательно — его увидят обе стороны.';
        if (outcome === 'PARTIAL' && !(Number(partial) > 0 && (!milestone || Number(partial) < milestone.amount))) return 'Укажите сумму к оплате меньше суммы этапа.';
        if (outcome === 'REWORK_REQUIRED' && !reworkDate) return 'Укажите срок доработки.';
        return null;
    };

    const resolve = async () => {
        setBusy(true);
        setError('');
        try {
            await disputesApi.resolve(dispute.id, isPayment
                ? { resolutionNotes: notes.trim(), confirmMilestone: outcome === 'PAYMENT_RECEIVED' }
                : {
                    resolutionNotes: notes.trim(),
                    outcome: outcome as DisputeOutcome,
                    partialAmount: outcome === 'PARTIAL' ? Number(partial) : undefined,
                    reworkDueAt: outcome === 'REWORK_REQUIRED' ? new Date(`${reworkDate}T23:59:00`).toISOString() : undefined,
                });
            setConfirm(false);
            queryClient.invalidateQueries({ queryKey: ['disputes'] });
        } catch (err) {
            const e = err as { response?: { data?: { message?: string } } };
            setError(e?.response?.data?.message || 'Не удалось сохранить решение.');
            setConfirm(false);
        } finally {
            setBusy(false);
        }
    };

    const chosen = options.find((o) => o.value === outcome);

    return (
        <div className="container">
            <PageHeader crumbs={[{ label: 'Споры', href: '/admin/disputes' }, { label: `№ ${dispute.id.slice(0, 8).toUpperCase()}` }]} title="" />
            <div className={styles.layout3}>
                <div className="stackCol">
                    <DisputeSummary dispute={dispute} order={order} milestone={milestone} />
                    {milestone && <MilestoneJournal orderId={dispute.orderId} milestoneId={dispute.milestoneId} />}
                </div>
                <DisputeChat dispute={dispute} />
                {!resolved && (
                    <Card title="Решение" icon={<Shield size={20} />} className={styles.sticky}>
                        {milestone && <p className="text-secondary">Сумма этапа: <b>{formatPrice(milestone.amount)}</b></p>}
                        <div className={styles.options} role="radiogroup">
                            {options.map((o) => (
                                <label key={o.value} className={cx(styles.option, outcome === o.value && styles.optionOn)}>
                                    <input type="radio" name="outcome" checked={outcome === o.value} onChange={() => setOutcome(o.value)} />
                                    <span><b>{o.label}</b><span className={styles.optionHint}>{o.hint}</span></span>
                                </label>
                            ))}
                        </div>
                        {outcome === 'PARTIAL' && <Input label="Сумма к оплате, ₸" type="number" min={1} value={partial} onChange={(e) => setPartial(e.target.value)} />}
                        {outcome === 'REWORK_REQUIRED' && <Input label="Срок доработки" type="date" value={reworkDate} onChange={(e) => setReworkDate(e.target.value)} />}
                        <Textarea label="Обоснование" required rows={4} value={notes} onChange={(e) => setNotes(e.target.value)} hint="Видно обеим сторонам и записывается в журнал этапа." />
                        {error && <Banner tone="danger">{error}</Banner>}
                        <Button fullWidth onClick={() => { const v = validate(); if (v) setError(v); else { setError(''); setConfirm(true); } }}>Вынести решение</Button>
                    </Card>
                )}
            </div>

            <Modal isOpen={confirm} onClose={() => setConfirm(false)} title="Подтвердите решение" size="sm">
                <p><b>{chosen?.label}</b></p>
                <p className="text-secondary">{chosen?.hint}</p>
                {outcome === 'PARTIAL' && <p>К оплате: <b>{formatPrice(Number(partial))}</b></p>}
                {outcome === 'REWORK_REQUIRED' && <p>Срок: <b>{reworkDate}</b></p>}
                <Banner tone="warning">Решение окончательное в рамках платформы и сразу меняет статусы этапа и оплаты.</Banner>
                <div className={styles.actions}>
                    <Button variant="secondary" onClick={() => setConfirm(false)} disabled={busy}>Отмена</Button>
                    <Button onClick={resolve} isLoading={busy}>Подтвердить</Button>
                </div>
            </Modal>
        </div>
    );
}
