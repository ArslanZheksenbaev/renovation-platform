'use client';

import React, { useState } from 'react';
import { AlertCircle, Camera, Edit3 } from 'lucide-react';
import { Button } from '@/components/Button';
import { CriteriaEditor, cleanCriteria, hasCriteria } from '@/components/CriteriaEditor';
import { milestonesApi } from '@/api/milestones.api';
import type {
    CriterionInput,
    CriterionReview,
    Milestone,
    MilestoneCriterion,
} from '@/types/order.types';
import { StatusPill } from '@/components/ui';
import styles from './MilestoneCriteriaPanel.module.css';

interface Props {
    orderId: string;
    milestone: Milestone;
    role?: string;
    /** Called after any change, so the page can refetch the milestone */
    onChanged: () => void;
    /** Called when the review was sent (CONFIRMED / REWORK / DISPUTED) */
    onReviewed?: (milestone: Milestone) => void;
}

function errorMessage(err: unknown, fallback: string): string {
    const e = err as { response?: { data?: { message?: string } } };
    return e?.response?.data?.message || fallback;
}

/**
 * Критерии приёмки этапа (ТЗ-2):
 * — заказчик проверяет каждый критерий при сдаче (MET / NOT_MET с обязательным комментарием);
 * — до начала работ заказчик редактирует критерии, бригада предлагает правки, заказчик их принимает.
 */
export function MilestoneCriteriaPanel({ orderId, milestone, role, onChanged, onReviewed }: Props) {
    const isCustomer = role === 'CUSTOMER';
    const isBrigade = role === 'BRIGADE';
    const criteria = milestone.criteria ?? [];
    const active = criteria.filter((c) => c.state === 'ACTIVE');
    const proposals = criteria.filter((c) => c.state === 'PROPOSED' || c.proposedText);
    const editable = milestone.status === 'PENDING' && (milestone.media ?? []).length === 0;
    const reviewing = isCustomer && milestone.status === 'SUBMITTED';

    const [verdicts, setVerdicts] = useState<Record<string, { result?: 'MET' | 'NOT_MET'; comment: string }>>({});
    const [editing, setEditing] = useState(false);
    const [draft, setDraft] = useState<CriterionInput[]>([]);
    const [proposal, setProposal] = useState<{ criterionId?: string; text: string } | null>(null);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');

    const pending = active.filter((c) => c.result === 'PENDING');
    const photosFor = (c: MilestoneCriterion) =>
        (milestone.media ?? []).filter((m) => m.criterionId === c.id).length;

    const run = async (action: () => Promise<void>, fallback: string) => {
        setBusy(true);
        setError('');
        try {
            await action();
        } catch (err) {
            setError(errorMessage(err, fallback));
        } finally {
            setBusy(false);
        }
    };

    const submitReview = () => {
        const results: CriterionReview[] = [];
        for (const c of pending) {
            const v = verdicts[c.id];
            if (!v?.result) {
                setError('Отметьте каждый критерий: выполнен или нет');
                return;
            }
            if (v.result === 'NOT_MET' && !v.comment.trim()) {
                setError(`Напишите, что не так с критерием «${c.text}»`);
                return;
            }
            results.push({ criterionId: c.id, result: v.result, comment: v.comment.trim() || undefined });
        }
        run(async () => {
            const updated = await milestonesApi.review(orderId, milestone.id, results);
            onReviewed?.(updated);
            onChanged();
        }, 'Не удалось отправить проверку');
    };

    const saveCriteria = () => {
        if (!hasCriteria(draft)) {
            setError('Нужен хотя бы один критерий');
            return;
        }
        run(async () => {
            await milestonesApi.replaceCriteria(orderId, milestone.id, cleanCriteria(draft));
            setEditing(false);
            onChanged();
        }, 'Не удалось сохранить критерии');
    };

    const sendProposal = () => {
        if (!proposal?.text.trim()) {
            setError('Опишите предлагаемый критерий');
            return;
        }
        run(async () => {
            await milestonesApi.proposeCriterion(orderId, milestone.id, {
                criterionId: proposal.criterionId,
                text: proposal.text.trim(),
            });
            setProposal(null);
            onChanged();
        }, 'Не удалось отправить предложение');
    };

    if (criteria.length === 0 && !(isCustomer && editable)) {
        return null;
    }

    return (
        <div className={styles.panel}>
            <div className={styles.title}>
                Критерии приёмки этапа ({active.length})
                {isCustomer && editable && !editing && (
                    <button
                        type="button"
                        className={styles.link}
                        onClick={() => {
                            setDraft(active.map((c) => ({ text: c.text, photoRequired: c.photoRequired })));
                            setEditing(true);
                        }}
                    >
                        <Edit3 size={14} /> Изменить
                    </button>
                )}
            </div>

            {editing ? (
                <>
                    <CriteriaEditor value={draft} onChange={setDraft} />
                    <p className={styles.hint}>
                        Если договор уже сформирован, он будет пересоздан, и его нужно будет подписать заново.
                    </p>
                    <div className={styles.actions}>
                        <Button fullWidth onClick={saveCriteria} isLoading={busy}>Сохранить</Button>
                        <Button fullWidth variant="ghost" onClick={() => setEditing(false)} disabled={busy}>Отмена</Button>
                    </div>
                </>
            ) : (
                <ul className={styles.list}>
                    {active.map((c) => (
                        <li key={c.id} className={styles.item}>
                            <div className={styles.itemHead}>
                                <div className={styles.itemMain}>
                                    <span className={styles.itemText}>{c.text}</span>
                                    <span className={styles.itemMeta}>
                                        {c.photoRequired && (
                                            <span className={styles.badge} title="Для критерия нужно отдельное фото">
                                                <Camera size={12} /> Требуется фото · {photosFor(c)}
                                            </span>
                                        )}
                                    </span>
                                </div>
                                <StatusPill kind="criterion" status={c.result} size="sm" />
                            </div>
                            {c.comment && <div className={styles.comment}>{c.comment}</div>}

                            {reviewing && c.result === 'PENDING' && (
                                <div className={styles.verdict}>
                                    <div className={styles.verdictButtons}>
                                        {(['MET', 'NOT_MET'] as const).map((r) => (
                                            <button
                                                key={r}
                                                type="button"
                                                className={`${styles.verdictBtn} ${verdicts[c.id]?.result === r ? styles[`verdict_${r}`] : ''}`}
                                                onClick={() => setVerdicts({
                                                    ...verdicts,
                                                    [c.id]: { result: r, comment: verdicts[c.id]?.comment ?? '' },
                                                })}
                                            >
                                                {r === 'MET' ? 'Выполнено' : 'Не выполнено'}
                                            </button>
                                        ))}
                                    </div>
                                    {verdicts[c.id]?.result === 'NOT_MET' && (
                                        <textarea
                                            className={styles.textarea}
                                            rows={2}
                                            maxLength={2000}
                                            placeholder="Что именно не так? (обязательно)"
                                            value={verdicts[c.id]?.comment ?? ''}
                                            onChange={(e) => setVerdicts({
                                                ...verdicts,
                                                [c.id]: { result: 'NOT_MET', comment: e.target.value },
                                            })}
                                        />
                                    )}
                                </div>
                            )}

                            {isBrigade && editable && !c.proposedText && (
                                <button
                                    type="button"
                                    className={styles.link}
                                    onClick={() => setProposal({ criterionId: c.id, text: c.text })}
                                >
                                    Предложить правку
                                </button>
                            )}
                        </li>
                    ))}
                </ul>
            )}

            {/* ── Proposals of the brigade ── */}
            {proposals.length > 0 && !editing && (
                <div className={styles.proposals}>
                    <div className={styles.subtitle}>Предложения бригады</div>
                    {proposals.map((c) => (
                        <div key={c.id} className={styles.proposal}>
                            <div className={styles.comment}>
                                {c.state === 'PROPOSED'
                                    ? <>Новый критерий: «{c.text}»</>
                                    : <>«{c.text}» → «{c.proposedText}»</>}
                            </div>
                            {isCustomer && (
                                <div className={styles.actionsRow}>
                                    <Button
                                        onClick={() => run(async () => {
                                            await milestonesApi.acceptProposal(orderId, milestone.id, c.id);
                                            onChanged();
                                        }, 'Не удалось принять')}
                                        disabled={busy}
                                    >
                                        Принять
                                    </Button>
                                    <Button
                                        variant="ghost"
                                        onClick={() => run(async () => {
                                            await milestonesApi.rejectProposal(orderId, milestone.id, c.id);
                                            onChanged();
                                        }, 'Не удалось отклонить')}
                                        disabled={busy}
                                    >
                                        Отклонить
                                    </Button>
                                </div>
                            )}
                            {isBrigade && <div className={styles.hint}>Ждёт решения заказчика</div>}
                        </div>
                    ))}
                </div>
            )}

            {isBrigade && editable && !proposal && (
                <button type="button" className={styles.link} onClick={() => setProposal({ text: '' })}>
                    Предложить новый критерий
                </button>
            )}

            {proposal && (
                <div className={styles.proposalForm}>
                    <textarea
                        className={styles.textarea}
                        rows={2}
                        maxLength={300}
                        value={proposal.text}
                        placeholder="Текст критерия"
                        onChange={(e) => setProposal({ ...proposal, text: e.target.value })}
                    />
                    <div className={styles.actionsRow}>
                        <Button onClick={sendProposal} isLoading={busy}>Отправить</Button>
                        <Button variant="ghost" onClick={() => setProposal(null)} disabled={busy}>Отмена</Button>
                    </div>
                </div>
            )}

            {reviewing && pending.length > 0 && (
                <Button fullWidth onClick={submitReview} isLoading={busy}>
                    Отправить результат проверки
                </Button>
            )}

            {error && (
                <div className={styles.error}><AlertCircle size={14} /> {error}</div>
            )}
        </div>
    );
}

export default MilestoneCriteriaPanel;
