'use client';

import React, { useMemo, useState } from 'react';
import { AlertCircle, Info, Scale } from 'lucide-react';
import { Button } from '@/components/Button';
import { Modal } from '@/components/Modal';
import { useAcceptSplit, useProposeSplit, useRejectSplit, useSplitPolicy } from '@/hooks/useSplitProposals';
import { formatDate, formatPrice } from '@/utils/format';
import { apiErrorMessage, checkSplit, sharePercent } from '@/utils/splitPolicy';
import type { Milestone, Order, SplitProposal, SplitProposalStatus } from '@/types/order.types';
import styles from './SplitProposal.module.css';

const SEGMENT_COLORS = ['var(--primary)', 'var(--accent)', 'var(--primary-light)', 'var(--success)', 'var(--info)', 'var(--warning)'];

const STATUS_LABELS: Record<SplitProposalStatus, string> = {
    PENDING: 'Ждёт решения заказчика',
    ACCEPTED: 'Принято заказчиком',
    REJECTED: 'Отклонено заказчиком',
    WITHDRAWN: 'Отозвано',
    SUPERSEDED: 'Неактуально: этапы изменились',
};

function pct(amount: number, total: number): string {
    return `${sharePercent(amount, total).toLocaleString('ru-RU', { maximumFractionDigits: 1 })}%`;
}

function sortedMilestones(order: Pick<Order, 'milestones'>): Milestone[] {
    return [...(order.milestones ?? [])].sort((a, b) => a.sortOrder - b.sortOrder);
}

/** Полоса «деньги по этапам»: перекос видно сразу */
export function SplitShareBar({ amounts, total }: { amounts: number[]; total: number }) {
    return (
        <div className={styles.shareBar} aria-hidden>
            {amounts.map((a, i) => (
                <div
                    key={i}
                    className={styles.shareSegment}
                    style={{ width: `${sharePercent(a, total)}%`, background: SEGMENT_COLORS[i % SEGMENT_COLORS.length] }}
                />
            ))}
        </div>
    );
}

/** Текущая разбивка заказа: суммы, доли и сроки этапов */
export function MilestoneSplitList({ order }: { order: Pick<Order, 'milestones' | 'totalAmount'> }) {
    const milestones = sortedMilestones(order);
    if (milestones.length === 0) return null;
    return (
        <div className={styles.rows}>
            <SplitShareBar amounts={milestones.map((m) => m.amount)} total={order.totalAmount} />
            {milestones.map((m, i) => (
                <div key={m.id} className={styles.row}>
                    <span className={styles.rowTitle}>{i + 1}. {m.title}</span>
                    <span className={styles.rowAmount}>{formatPrice(m.amount)}</span>
                    <span className={styles.rowMeta}>
                        {pct(m.amount, order.totalAmount)} суммы{m.dueDate ? ` · срок ${formatDate(m.dueDate)}` : ''}
                    </span>
                </div>
            ))}
        </div>
    );
}

/** Минимум данных заказа для редактора разбивки (подходит и заказ, и карточка из ленты) */
export type SplitFormOrder = Pick<Order, 'id' | 'totalAmount' | 'milestonesRevision' | 'milestones'>;

export interface SplitFormPayload {
    baseRevision: number;
    comment?: string;
    items: { milestoneId: string; amount: number; dueDate?: string }[];
}

interface SplitProposalFormProps {
    order: SplitFormOrder;
    onDone: () => void;
    onCancel: () => void;
    /**
     * Свой способ отправки (отклик на заказ из ленты). Без него форма отправляет предложение разбивки
     * по заказу; ошибку нужно выбросить, чтобы форма показала её.
     */
    onSubmit?: (payload: SplitFormPayload) => Promise<void>;
    title?: string;
    subtitle?: string;
    submitLabel?: string;
    /** Скрыть кнопку «Отмена» (форма встроена в другую форму) */
    hideCancel?: boolean;
    /** Стартовые значения (правка уже отправленного отклика) */
    initialItems?: { milestoneId: string; amount: number; dueDate: string | null }[];
    initialComment?: string;
    onCommentChange?: (comment: string) => void;
}

/** Бригада предлагает свои суммы и сроки этапов (общая сумма заказа не меняется) */
export function SplitProposalForm({ order, onDone, onCancel, onSubmit, title, subtitle, submitLabel, hideCancel, initialItems, initialComment, onCommentChange }: SplitProposalFormProps) {
    const milestones = useMemo(() => sortedMilestones(order), [order]);
    const { data: policy } = useSplitPolicy();
    const propose = useProposeSplit(order.id);

    const initialById = new Map((initialItems ?? []).map((i) => [i.milestoneId, i]));
    const [amounts, setAmounts] = useState<number[]>(() => milestones.map((m) => initialById.get(m.id)?.amount ?? m.amount));
    const [dueDates, setDueDates] = useState<string[]>(() => milestones.map((m) => initialById.get(m.id)?.dueDate ?? m.dueDate ?? ''));
    const [comment, setComment] = useState(initialComment ?? '');
    const [error, setError] = useState('');
    const [submitting, setSubmitting] = useState(false);

    const total = order.totalAmount;
    const assigned = amounts.reduce((s, a) => s + (a || 0), 0);
    const balanced = assigned === total;
    const changed = milestones.some(
        (m, i) => amounts[i] !== m.amount || (dueDates[i] || '') !== (m.dueDate ?? ''),
    );
    const policyError = checkSplit(
        milestones.map((m, i) => ({ title: m.title, amount: amounts[i] })),
        total,
        policy,
    );

    const submit = async () => {
        setError('');
        const payload: SplitFormPayload = {
            baseRevision: order.milestonesRevision,
            comment: comment.trim() || undefined,
            items: milestones.map((m, i) => ({
                milestoneId: m.id,
                amount: amounts[i],
                dueDate: dueDates[i] && dueDates[i] !== (m.dueDate ?? '') ? dueDates[i] : undefined,
            })),
        };
        try {
            if (onSubmit) {
                setSubmitting(true);
                await onSubmit(payload);
            } else {
                await propose.mutateAsync(payload);
            }
            onDone();
        } catch (err) {
            setError(apiErrorMessage(err, 'Не удалось отправить предложение. Попробуйте позже.'));
        } finally {
            setSubmitting(false);
        }
    };

    return (
        <div className={styles.block}>
            <div className={styles.title}><Scale size={18} /> {title ?? 'Предложить другую разбивку'}</div>
            <p className={styles.subtitle}>
                {subtitle ?? 'Общая сумма заказа и состав этапов не меняются — только распределение денег и сроки. Если заказчик примет предложение, заказ сразу станет активным.'}
            </p>

            <SplitShareBar amounts={amounts} total={total} />

            <div className={styles.rows}>
                {milestones.map((m, i) => {
                    const amountChanged = amounts[i] !== m.amount;
                    return (
                        <div key={m.id} className={`${styles.row} ${amountChanged ? styles.rowChanged : ''}`}>
                            <span className={styles.rowTitle}>{i + 1}. {m.title}</span>
                            <span className={styles.rowAmount}>{pct(amounts[i] || 0, total)}</span>
                            <div className={styles.inputs}>
                                <div>
                                    <label className={styles.label}>Сумма, ₸ (сейчас {formatPrice(m.amount)})</label>
                                    <input
                                        type="number"
                                        min={1}
                                        className={styles.input}
                                        value={amounts[i] || ''}
                                        onChange={(e) => {
                                            const next = [...amounts];
                                            next[i] = parseInt(e.target.value) || 0;
                                            setAmounts(next);
                                        }}
                                    />
                                </div>
                                <div>
                                    <label className={styles.label}>Срок</label>
                                    <input
                                        type="date"
                                        className={styles.input}
                                        value={dueDates[i]}
                                        onChange={(e) => {
                                            const next = [...dueDates];
                                            next[i] = e.target.value;
                                            setDueDates(next);
                                        }}
                                    />
                                </div>
                            </div>
                        </div>
                    );
                })}
            </div>

            <div className={`${styles.total} ${balanced ? styles.totalOk : styles.totalWarn}`}>
                <span>Распределено</span>
                <span>{formatPrice(assigned)} из {formatPrice(total)}</span>
            </div>
            {!balanced && (
                <div className={styles.error}>
                    <AlertCircle size={16} />
                    {assigned > total ? 'Больше суммы заказа на ' : 'Не хватает '}
                    {formatPrice(Math.abs(total - assigned))}
                </div>
            )}
            {balanced && policyError && (
                <div className={styles.error}><AlertCircle size={16} />{policyError}</div>
            )}

            <div>
                <label className={styles.label}>Комментарий для заказчика</label>
                <textarea
                    className={`${styles.input} ${styles.textarea}`}
                    maxLength={1000}
                    value={comment}
                    onChange={(e) => { setComment(e.target.value); onCommentChange?.(e.target.value); }}
                    placeholder="Например: основной объём работ приходится на второй этап"
                />
            </div>

            {error && <div className={styles.error}><AlertCircle size={16} />{error}</div>}

            <div className={styles.actions}>
                <Button
                    fullWidth
                    onClick={submit}
                    isLoading={propose.isPending || submitting}
                    disabled={!balanced || !changed || !!policyError}
                >
                    {submitLabel ?? 'Отправить предложение'}
                </Button>
                {!hideCancel && (
                    <Button fullWidth variant="ghost" onClick={onCancel} disabled={propose.isPending || submitting}>
                        Отмена
                    </Button>
                )}
            </div>
        </div>
    );
}

interface SplitProposalCardProps {
    order: Order;
    proposal: SplitProposal;
    role?: string;
}

/** Предложение бригады: было → стало по каждому этапу; заказчик принимает или отклоняет */
export function SplitProposalCard({ order, proposal, role }: SplitProposalCardProps) {
    const accept = useAcceptSplit(order.id);
    const reject = useRejectSplit(order.id);
    const [showReject, setShowReject] = useState(false);
    const [showAccept, setShowAccept] = useState(false);
    const [reason, setReason] = useState('');
    const [error, setError] = useState('');

    const total = order.totalAmount;
    const canDecide = role === 'CUSTOMER' && proposal.status === 'PENDING' && !proposal.stale
        && order.status === 'PENDING_BRIGADE';

    const doAccept = async () => {
        setError('');
        try {
            await accept.mutateAsync(proposal.id);
            setShowAccept(false);
        } catch (err) {
            setShowAccept(false);
            setError(apiErrorMessage(err, 'Не удалось принять предложение.'));
        }
    };

    const doReject = async () => {
        setError('');
        try {
            await reject.mutateAsync({ proposalId: proposal.id, reason: reason.trim() || undefined });
            setShowReject(false);
        } catch (err) {
            setShowReject(false);
            setError(apiErrorMessage(err, 'Не удалось отклонить предложение.'));
        }
    };

    return (
        <div className={`${styles.block} ${canDecide ? styles.blockHighlight : ''}`}>
            <div className={styles.title}>
                <Scale size={18} />
                {role === 'CUSTOMER' ? 'Бригада предлагает другую разбивку оплаты' : 'Ваше предложение по разбивке'}
            </div>
            <span className={`${styles.status} ${styles[`status${proposal.status}`]}`}>
                {proposal.stale ? STATUS_LABELS.SUPERSEDED : STATUS_LABELS[proposal.status]}
                {proposal.decidedAt ? ` · ${formatDate(proposal.decidedAt)}` : ''}
            </span>

            <SplitShareBar amounts={proposal.items.map((i) => i.amount)} total={total} />

            <div className={styles.rows}>
                {proposal.items.map((item, i) => {
                    const amountChanged = item.amount !== item.oldAmount;
                    const dateChanged = (item.dueDate ?? '') !== (item.oldDueDate ?? '');
                    return (
                        <div key={item.milestoneId} className={`${styles.row} ${amountChanged || dateChanged ? styles.rowChanged : ''}`}>
                            <span className={styles.rowTitle}>{i + 1}. {item.title}</span>
                            <span className={styles.rowAmount}>
                                {amountChanged && <span className={styles.old}>{formatPrice(item.oldAmount)}</span>}
                                {formatPrice(item.amount)}
                            </span>
                            <span className={styles.rowMeta}>
                                {amountChanged
                                    ? `${pct(item.oldAmount, total)} → ${pct(item.amount, total)}`
                                    : pct(item.amount, total)}
                                {dateChanged
                                    ? ` · срок ${item.oldDueDate ? formatDate(item.oldDueDate) : '—'} → ${item.dueDate ? formatDate(item.dueDate) : '—'}`
                                    : item.dueDate ? ` · срок ${formatDate(item.dueDate)}` : ''}
                            </span>
                        </div>
                    );
                })}
            </div>

            {proposal.comment && <div className={styles.comment}>{proposal.comment}</div>}
            {proposal.status === 'REJECTED' && (
                <div className={styles.note}>
                    <Info size={16} />
                    <span>
                        Заказчик оставил свою разбивку{proposal.decisionReason ? `: «${proposal.decisionReason}»` : '.'}
                        {role === 'BRIGADE' && ' Можно принять заказ, предложить другой вариант или отказаться.'}
                    </span>
                </div>
            )}

            {error && <div className={styles.error}><AlertCircle size={16} />{error}</div>}

            {canDecide && (
                <div className={styles.actions}>
                    <Button fullWidth onClick={() => setShowAccept(true)}>Принять разбивку бригады</Button>
                    <Button fullWidth variant="outline" onClick={() => setShowReject(true)}>Оставить мою разбивку</Button>
                </div>
            )}

            <Modal isOpen={showAccept} onClose={() => setShowAccept(false)} title="Принять разбивку бригады?">
                <div className={styles.rows}>
                    <p className={styles.subtitle}>
                        Суммы и сроки этапов изменятся, как предложила бригада. Бригада согласна на эти условия,
                        поэтому заказ сразу станет активным и можно будет перейти к договору.
                    </p>
                    <Button fullWidth onClick={doAccept} isLoading={accept.isPending}>Принять</Button>
                    <Button fullWidth variant="ghost" onClick={() => setShowAccept(false)} disabled={accept.isPending}>
                        Отмена
                    </Button>
                </div>
            </Modal>

            <Modal isOpen={showReject} onClose={() => setShowReject(false)} title="Оставить вашу разбивку?">
                <div className={styles.rows}>
                    <p className={styles.subtitle}>
                        Бригада увидит ваш ответ и решит: принять заказ на ваших условиях, предложить другой вариант
                        или отказаться.
                    </p>
                    <div>
                        <label className={styles.label}>Причина (необязательно)</label>
                        <textarea
                            className={`${styles.input} ${styles.textarea}`}
                            maxLength={1000}
                            value={reason}
                            onChange={(e) => setReason(e.target.value)}
                        />
                    </div>
                    <Button fullWidth variant="outline" onClick={doReject} isLoading={reject.isPending}>
                        Отклонить предложение
                    </Button>
                    <Button fullWidth variant="ghost" onClick={() => setShowReject(false)} disabled={reject.isPending}>
                        Отмена
                    </Button>
                </div>
            </Modal>
        </div>
    );
}
