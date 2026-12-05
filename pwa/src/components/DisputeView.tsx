'use client';

import React, { useEffect, useRef, useState } from 'react';
import Link from 'next/link';
import { Send, Shield } from 'lucide-react';
import { Button } from '@/components/Button';
import { Banner, Card, StatusPill, cx } from '@/components/ui';
import { disputesApi } from '@/api/disputes.api';
import { useAuthStore } from '@/store/auth';
import { formatCountdown, formatDateTime, formatPrice, formatDateShort } from '@/utils/format';
import { DISPUTE_FLOW } from '@/utils/statuses';
import type { Dispute, DisputeMessage, Milestone, Order } from '@/types/order.types';
import styles from './DisputeView.module.css';

const OUTCOME_TEXT: Record<string, string> = {
    ACCEPTED: 'Этап принят',
    PARTIAL: 'Этап принят частично — сумма к оплате снижена',
    REWORK_REQUIRED: 'Требуется доработка этапа',
    PAYMENT_RECEIVED: 'Оплата признана полученной',
    PAYMENT_NOT_RECEIVED: 'Оплата не получена — этап снова к оплате',
};

export const NEGOTIATION_HOURS = 48;

/** Шаги спора: Открыт → Переговоры (48 ч) → У модератора → Решён */
export function DisputeSteps({ status }: { status: Dispute['status'] }) {
    const idx = status === 'CLOSED' ? DISPUTE_FLOW.length - 1 : DISPUTE_FLOW.indexOf(status as typeof DISPUTE_FLOW[number]);
    return (
        <ol className={styles.flow}>
            {DISPUTE_FLOW.map((s, i) => (
                <li key={s} className={cx(i < idx && styles.flowDone, i === idx && styles.flowCurrent)}>
                    <StatusPill kind="dispute" status={s} size="sm" />
                </li>
            ))}
        </ol>
    );
}

export function DisputeSummary({ dispute, order, milestone }: { dispute: Dispute; order?: Order; milestone?: Milestone }) {
    const negotiationEnds = new Date(new Date(dispute.createdAt).getTime() + NEGOTIATION_HOURS * 3_600_000).toISOString();
    const left = ['OPEN', 'NEGOTIATING'].includes(dispute.status) ? formatCountdown(negotiationEnds) : null;
    const criteria = (milestone?.criteria ?? []).filter((c) => dispute.criterionIds?.includes(c.id));
    const resolved = dispute.status === 'RESOLVED' || dispute.status === 'CLOSED';

    return (
        <Card>
            <div className={styles.head}>
                <div className={styles.headText}>
                    <span className="text-secondary">
                        {dispute.type === 'PAYMENT' ? 'Спор по оплате' : 'Спор по этапу'} · открыт {formatDateTime(dispute.createdAt)}
                        {dispute.raisedByName ? ` · ${dispute.raisedByName}` : ''}
                    </span>
                    <h1 className={styles.title}>{milestone?.title ?? 'Этап'}</h1>
                    {order && (
                        <Link href={`/orders/${order.id}/milestones/${dispute.milestoneId}`} className={styles.link}>
                            {order.title} → этап
                        </Link>
                    )}
                </div>
                <StatusPill kind="dispute" status={dispute.status} />
            </div>
            <DisputeSteps status={dispute.status} />
            {left && <Banner tone="warning">До передачи модератору: {left}. Попробуйте договориться в переписке.</Banner>}
            <div className={styles.claim}>
                <span className={styles.label}>Суть претензии</span>
                <p>{dispute.description}</p>
            </div>
            {criteria.length > 0 && (
                <div className={styles.claim}>
                    <span className={styles.label}>Спорные критерии</span>
                    <ul>{criteria.map((c) => <li key={c.id}>{c.text}</li>)}</ul>
                </div>
            )}
            {resolved && (
                <div className={styles.decision}>
                    <span className={styles.label}><Shield size={14} /> Решение администратора{dispute.resolvedAt ? ` · ${formatDateShort(dispute.resolvedAt)}` : ''}</span>
                    {dispute.outcome && <b>{OUTCOME_TEXT[dispute.outcome] ?? dispute.outcome}</b>}
                    {dispute.outcome === 'PARTIAL' && dispute.partialAmount != null && <span>К оплате: {formatPrice(dispute.partialAmount)}</span>}
                    {dispute.outcome === 'REWORK_REQUIRED' && dispute.reworkDueAt && <span>Срок доработки: {formatDateShort(dispute.reworkDueAt)}</span>}
                    {dispute.resolutionNotes && <p>{dispute.resolutionNotes}</p>}
                    <span className={styles.note}>Решение администратора — рекомендация сторонам и не лишает права обратиться в суд.</span>
                </div>
            )}
        </Card>
    );
}

export function DisputeChat({ dispute, onSent }: { dispute: Dispute; onSent?: (m: DisputeMessage) => void }) {
    const { user } = useAuthStore();
    const [text, setText] = useState('');
    const [sending, setSending] = useState(false);
    const [error, setError] = useState('');
    // Отправленные в этой сессии сообщения добавляются к пришедшим с сервера до следующей загрузки спора
    const [sent, setSent] = useState<DisputeMessage[]>([]);
    const known = new Set((dispute.messages ?? []).map((m) => m.id));
    const messages = [...(dispute.messages ?? []), ...sent.filter((m) => !known.has(m.id))];
    const endRef = useRef<HTMLDivElement>(null);
    const closed = dispute.status === 'RESOLVED' || dispute.status === 'CLOSED';

    useEffect(() => {
        endRef.current?.scrollIntoView({ block: 'nearest' });
    }, [messages.length]);

    const send = async (e: React.FormEvent) => {
        e.preventDefault();
        if (!text.trim()) return;
        setSending(true);
        setError('');
        try {
            const m = await disputesApi.sendMessage(dispute.id, text.trim());
            setSent((prev) => [...prev, m]);
            setText('');
            onSent?.(m);
        } catch (err) {
            const e2 = err as { response?: { data?: { message?: string } } };
            setError(e2?.response?.data?.message || 'Не удалось отправить сообщение.');
        } finally {
            setSending(false);
        }
    };

    return (
        <Card title="Переписка" className={styles.chatCard}>
            <div className={styles.chat}>
                {messages.length === 0 && <p className="text-secondary">Сообщений пока нет. Опишите позицию и предложите решение.</p>}
                {messages.map((m) => {
                    const mine = m.senderId === user?.id;
                    const admin = !mine && /админ|модератор/i.test(m.senderName ?? '');
                    return (
                        <div key={m.id} className={cx(styles.msg, mine && styles.mine, admin && styles.admin)}>
                            <span className={styles.msgAuthor}>{mine ? 'Вы' : m.senderName ?? 'Участник'}</span>
                            <p>{m.content}</p>
                            <span className={styles.msgTime}>{formatDateTime(m.createdAt)}</span>
                        </div>
                    );
                })}
                <div ref={endRef} />
            </div>
            {error && <Banner tone="danger">{error}</Banner>}
            {closed ? (
                <p className="text-muted">Спор закрыт, переписка доступна только для чтения.</p>
            ) : (
                <form className={styles.form} onSubmit={send}>
                    <textarea
                        className={styles.input}
                        rows={2}
                        maxLength={2000}
                        value={text}
                        onChange={(e) => setText(e.target.value)}
                        placeholder="Сообщение…"
                        onKeyDown={(e) => { if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) send(e); }}
                    />
                    <Button type="submit" isLoading={sending} disabled={!text.trim()} icon={<Send size={16} />} aria-label="Отправить">Отправить</Button>
                </form>
            )}
        </Card>
    );
}
