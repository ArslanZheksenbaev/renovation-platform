'use client';

import React, { useState } from 'react';
import Link from 'next/link';
import { useParams } from 'next/navigation';
import { useQueryClient } from '@tanstack/react-query';
import { ArrowLeft, Camera, CheckCircle2, Clock, Download, MessageSquare, RefreshCw, Upload } from 'lucide-react';
import { Button } from '@/components/Button';
import { Modal } from '@/components/Modal';
import { PaymentBlock } from '@/components/PaymentBlock';
import { MilestoneCriteriaPanel } from '@/components/MilestoneCriteriaPanel';
import { MilestoneJournal } from '@/components/MilestoneJournal';
import { Banner, Card, Checkbox, Empty, PageLoader, StatusPill, Textarea, cx } from '@/components/ui';
import { useMilestone } from '@/hooks/useMilestones';
import { useOrder } from '@/hooks/useOrders';
import { paymentKeys, useOrderPayments } from '@/hooks/usePayments';
import { useOpenAct, useOrderActs } from '@/hooks/useDocuments';
import { milestonesApi } from '@/api/milestones.api';
import { useAuthStore } from '@/store/auth';
import { formatCountdown, formatDateShort, formatDateTime, formatPrice } from '@/utils/format';
import { sortedMilestones } from '@/utils/orderInsights';
import type { Milestone } from '@/types/order.types';
import styles from './milestone-detail.module.css';

function errorMessage(err: unknown, fallback: string): string {
    const e = err as { response?: { data?: { message?: string } } };
    return e?.response?.data?.message || fallback;
}

export default function MilestoneDetailPage() {
    const params = useParams();
    const queryClient = useQueryClient();
    const { user } = useAuthStore();
    const role = user?.role;
    const isCustomer = role === 'CUSTOMER';
    const isBrigade = role === 'BRIGADE';

    const orderId = params.id as string;
    const milestoneId = params.milestoneId as string;

    const { data: milestone, isLoading, isError, refetch } = useMilestone(orderId, milestoneId);
    const { data: order } = useOrder(orderId);
    const { data: orderPayments } = useOrderPayments(orderId);
    const { data: acts } = useOrderActs(orderId, milestone?.status === 'CONFIRMED');
    const openAct = useOpenAct(orderId);

    const [isConfirming, setIsConfirming] = useState(false);
    const [isDisputing, setIsDisputing] = useState(false);
    const [showDispute, setShowDispute] = useState(false);
    const [showConfirm, setShowConfirm] = useState(false);
    const [disputeText, setDisputeText] = useState('');
    const [disputeCriteria, setDisputeCriteria] = useState<string[]>([]);
    const [notice, setNotice] = useState<{ tone: 'success' | 'warning' | 'danger'; text: string } | null>(null);
    const [error, setError] = useState('');
    const [lightbox, setLightbox] = useState<string | null>(null);

    const refresh = () => {
        refetch();
        queryClient.invalidateQueries({ queryKey: paymentKeys.byOrder(orderId) });
    };

    if (isLoading) return <PageLoader />;
    if (isError || !milestone) {
        return (
            <div className="container">
                <Banner tone="danger" title="Не удалось загрузить этап"
                    action={<Button size="sm" variant="secondary" onClick={() => refetch()} icon={<RefreshCw size={14} />}>Повторить</Button>}>
                    Этап не найден или у вас нет к нему доступа.
                </Banner>
            </div>
        );
    }

    const all = sortedMilestones(order);
    const index = all.findIndex((m) => m.id === milestone.id);
    const payment = orderPayments?.payments.find((p) => p.milestoneId === milestoneId);
    const unpaidBefore = payment
        ? (orderPayments?.payments ?? [])
            .filter((p) => p.milestoneSortOrder < payment.milestoneSortOrder && ['DUE', 'MARKED_PAID', 'DISPUTED'].includes(p.status))
            .reduce((sum, p) => sum + p.amount, 0)
        : 0;
    const act = acts?.find((a) => a.milestoneId === milestoneId);

    const media = milestone.media ?? [];
    const activeCriteria = (milestone.criteria ?? []).filter((c) => c.state === 'ACTIVE');
    const notMet = activeCriteria.filter((c) => c.result === 'NOT_MET');
    const canSubmit = isBrigade && (milestone.status === 'PENDING' || milestone.status === 'REWORK');
    const canReview = isCustomer && milestone.status === 'SUBMITTED';
    const canDispute = canReview || (isBrigade && milestone.status === 'REWORK');
    const criterionText = (id?: string) => activeCriteria.find((c) => c.id === id)?.text;
    const autoLeft = milestone.status === 'SUBMITTED' ? formatCountdown(milestone.autoConfirmAt) : null;
    const reworkLeft = milestone.status === 'REWORK' ? formatCountdown(milestone.reworkDueAt) : null;
    const reworkOverdue = milestone.status === 'REWORK' && milestone.reworkDueAt && !reworkLeft;
    const contractNotSigned = canSubmit && order && order.status === 'ACTIVE';

    const subline = [
        milestone.dueDate && `Срок по договору: ${formatDateShort(milestone.dueDate)}`,
        milestone.submittedAt && `Сдан ${formatDateTime(milestone.submittedAt)}`,
        milestone.confirmedAt && `Принят ${formatDateTime(milestone.confirmedAt)}`,
    ].filter(Boolean).join(' · ');

    const handleConfirm = async () => {
        setIsConfirming(true);
        setError('');
        try {
            await milestonesApi.confirm(orderId, milestoneId);
            setShowConfirm(false);
            setNotice({ tone: 'success', text: 'Этап принят. Оплата стала к оплате — переведите её бригаде напрямую и нажмите «Оплатил».' });
            refresh();
        } catch (err) {
            setShowConfirm(false);
            setError(errorMessage(err, 'Не удалось принять этап'));
        } finally {
            setIsConfirming(false);
        }
    };

    const handleDispute = async () => {
        if (!disputeText.trim()) {
            setError('Опишите суть претензии');
            return;
        }
        setIsDisputing(true);
        setError('');
        try {
            await milestonesApi.openDispute(orderId, milestoneId, {
                description: disputeText.trim(),
                criterionIds: disputeCriteria.length > 0 ? disputeCriteria : undefined,
            });
            setShowDispute(false);
            setNotice({ tone: 'warning', text: 'Спор открыт. У сторон 48 часов на переговоры, затем спор перейдёт к модератору.' });
            refresh();
        } catch (err) {
            setError(errorMessage(err, 'Не удалось открыть спор'));
        } finally {
            setIsDisputing(false);
        }
    };

    const handleReviewed = (updated: Milestone) => {
        if (updated.status === 'CONFIRMED') {
            setNotice({ tone: 'success', text: 'Все критерии выполнены — этап принят. Переведите оплату бригаде напрямую и нажмите «Оплатил».' });
        } else if (updated.status === 'DISPUTED') {
            setNotice({ tone: 'danger', text: 'Это третий отказ в приёмке, поэтому открыт спор. Решение примет администратор.' });
        } else {
            setNotice({ tone: 'warning', text: 'Этап отправлен на доработку. Бригада исправит замечания и сдаст его снова.' });
        }
    };

    return (
        <div className="container">
            <Link href={`/orders/${orderId}`} className={styles.back}>
                <ArrowLeft size={16} /> {order?.title ?? 'К заказу'}
            </Link>

            {/* ── Header ── */}
            <section className={styles.header}>
                <div className={styles.headerMain}>
                    <div className={styles.meta}>
                        {index >= 0 && <span className="text-secondary">Этап {index + 1} из {all.length}</span>}
                        <StatusPill kind="milestone" status={milestone.status} size="sm" />
                        {reworkOverdue && <StatusPill kind="milestone" status="REWORK_OVERDUE" size="sm" />}
                        {act && <span className="mono text-secondary">Акт {act.number}</span>}
                    </div>
                    <h1 className={styles.title}>{milestone.title}</h1>
                    {subline && <p className="text-secondary">{subline}</p>}
                </div>
                <div className={styles.headerSide}>
                    <span className={styles.amount}>{formatPrice(milestone.amount)}</span>
                    {milestone.status === 'CONFIRMED' && (
                        <Button
                            size="sm"
                            icon={<Download size={16} />}
                            onClick={() => openAct.open(milestoneId)}
                            isLoading={openAct.isPending}
                        >
                            {act ? 'Скачать акт PDF' : 'Акт формируется…'}
                        </Button>
                    )}
                </div>
            </section>

            {notice && <Banner tone={notice.tone}>{notice.text}</Banner>}
            {openAct.error && <Banner tone="danger">{(openAct.error as Error).message}</Banner>}
            {autoLeft && (
                <Banner tone="info" icon={<Clock size={18} />}>
                    {isCustomer
                        ? `Проверьте этап. Если не ответить, он будет принят автоматически через ${autoLeft}.`
                        : `Этап на проверке у заказчика. Автоприёмка через ${autoLeft}.`}
                </Banner>
            )}
            {milestone.status === 'REWORK' && (
                <Banner tone={reworkOverdue ? 'danger' : 'warning'} title="Нужна доработка">
                    {notMet.length > 0
                        ? `Не выполнено: ${notMet.map((c) => `«${c.text}»${c.comment ? ` — ${c.comment.trim().replace(/[.!?…\s]+$/, '')}` : ''}`).join('; ')}.`
                        : milestone.disputeReason || 'Исправьте замечания и сдайте этап снова.'}
                    {milestone.reworkDueAt && ` Срок доработки: ${formatDateShort(milestone.reworkDueAt)}${reworkLeft ? ` (осталось ${reworkLeft})` : ' — истёк'}.`}
                </Banner>
            )}
            {milestone.status === 'DISPUTED' && (
                <Banner tone="danger" title="По этапу открыт спор">
                    {milestone.disputeReason ?? 'Стороны договариваются 48 часов, затем спор переходит к модератору.'}
                </Banner>
            )}
            {error && <Banner tone="danger">{error}</Banner>}

            <div className={styles.grid}>
                {/* ── Left: description, criteria, photos ── */}
                <div className={styles.column}>
                    {milestone.description && (
                        <Card title="Описание работ" compact>
                            <p className={styles.text}>{milestone.description}</p>
                        </Card>
                    )}

                    <MilestoneCriteriaPanel
                        orderId={orderId}
                        milestone={milestone}
                        role={role}
                        onChanged={refresh}
                        onReviewed={handleReviewed}
                    />

                    <Card title={`Фотоотчёт${media.length ? ` (${media.length})` : ''}`}>
                        {media.length === 0 ? (
                            <Empty
                                icon={<Camera size={24} />}
                                title="Фотоотчёт ещё не загружен"
                                text={isBrigade ? 'Фото обязательны: прикрепите их при сдаче этапа.' : 'Бригада прикрепит фото, когда сдаст этап.'}
                            />
                        ) : (
                            <div className={styles.photos}>
                                {media.map((m) => (
                                    <figure key={m.id} className={styles.photo}>
                                        <button type="button" className={styles.photoBtn} onClick={() => setLightbox(m.fileUrl)}>
                                            {/* eslint-disable-next-line @next/next/no-img-element */}
                                            <img src={m.fileUrl} alt={criterionText(m.criterionId) ?? 'Фото этапа'} loading="lazy" />
                                            {m.exifWarning && (
                                                <span className={styles.exifWarn}>{m.exifTakenAt ? 'Старое фото?' : 'Нет даты съёмки'}</span>
                                            )}
                                        </button>
                                        <figcaption>
                                            <span className={styles.caption}>{criterionText(m.criterionId) ?? 'Общее фото этапа'}</span>
                                            <span className={cx('mono', styles.captionMeta)}>
                                                {m.exifTakenAt ? `EXIF: ${formatDateTime(m.exifTakenAt)}` : `Загружено: ${formatDateTime(m.createdAt)}`}
                                                {m.sha256 && ` · SHA-256: ${m.sha256.slice(0, 4)}…${m.sha256.slice(-4)}`}
                                            </span>
                                        </figcaption>
                                    </figure>
                                ))}
                            </div>
                        )}
                    </Card>

                    {/* ── Actions ── */}
                    {(canSubmit || canReview || canDispute) && (
                        <Card compact>
                            <div className={styles.actions}>
                                {canSubmit && (
                                    <Button
                                        href={contractNotSigned ? undefined : `/orders/${orderId}/milestones/${milestoneId}/submit`}
                                        disabled={!!contractNotSigned}
                                        icon={<Upload size={18} />}
                                    >
                                        {milestone.status === 'REWORK' ? 'Сдать этап снова' : 'Сдать этап'}
                                    </Button>
                                )}
                                {canReview && activeCriteria.length === 0 && (
                                    <Button onClick={() => setShowConfirm(true)} icon={<CheckCircle2 size={18} />}>Принять этап</Button>
                                )}
                                {canDispute && (
                                    <Button variant="secondary" onClick={() => { setError(''); setShowDispute(true); }} icon={<MessageSquare size={18} />}>
                                        {isBrigade ? 'Не согласны — открыть спор' : 'Открыть спор'}
                                    </Button>
                                )}
                            </div>
                            {contractNotSigned && (
                                <p className="text-secondary">Сдать этап можно после того, как обе стороны подпишут договор.</p>
                            )}
                        </Card>
                    )}
                </div>

                {/* ── Right: payment, journal ── */}
                <aside className={styles.column}>
                    {payment ? (
                        <PaymentBlock
                            orderId={orderId}
                            payment={payment}
                            role={role}
                            unpaidBefore={unpaidBefore}
                            contractAmount={milestone.amount}
                        />
                    ) : (
                        <Card title="Оплата этапа">
                            <p className="text-secondary">Оплата станет доступна после приёмки этапа.</p>
                        </Card>
                    )}
                    <MilestoneJournal orderId={orderId} milestoneId={milestoneId} />
                </aside>
            </div>

            {/* Confirm without criteria */}
            <Modal isOpen={showConfirm} onClose={() => setShowConfirm(false)} title="Принять этап?" size="sm">
                <p className="text-secondary">
                    Этап будет принят, сформируется акт, а оплата {formatPrice(milestone.amount)} станет к оплате.
                </p>
                <div className={styles.modalActions}>
                    <Button variant="secondary" onClick={() => setShowConfirm(false)} disabled={isConfirming}>Отмена</Button>
                    <Button onClick={handleConfirm} isLoading={isConfirming}>Принять этап</Button>
                </div>
            </Modal>

            {/* Dispute */}
            <Modal isOpen={showDispute} onClose={() => setShowDispute(false)} title="Открыть спор по этапу">
                <Banner tone="info">48 часов на переговоры сторон, затем спор передаётся модератору.</Banner>
                <Textarea
                    label="Суть претензии"
                    required
                    rows={4}
                    placeholder={isBrigade
                        ? 'Например: перепад в пределах допуска — замер правилом показал 1 мм, фото приложено'
                        : 'Например: швы плитки в санузле неровные, видны перепады до 3 мм'}
                    value={disputeText}
                    onChange={(e) => setDisputeText(e.target.value)}
                />
                {activeCriteria.length > 0 && (
                    <div className={styles.disputeCriteria}>
                        <span className={styles.label}>Спорные критерии</span>
                        {activeCriteria.map((c) => (
                            <Checkbox
                                key={c.id}
                                label={c.text}
                                checked={disputeCriteria.includes(c.id)}
                                onChange={(e) => setDisputeCriteria(e.target.checked
                                    ? [...disputeCriteria, c.id]
                                    : disputeCriteria.filter((id) => id !== c.id))}
                            />
                        ))}
                    </div>
                )}
                {error && <Banner tone="danger">{error}</Banner>}
                <div className={styles.modalActions}>
                    <Button variant="secondary" onClick={() => setShowDispute(false)} disabled={isDisputing}>Отмена</Button>
                    <Button variant="danger" onClick={handleDispute} isLoading={isDisputing}>Открыть спор</Button>
                </div>
            </Modal>

            {/* Lightbox */}
            <Modal isOpen={!!lightbox} onClose={() => setLightbox(null)} title="Фото этапа" size="lg">
                {lightbox && (
                    <>
                        {/* eslint-disable-next-line @next/next/no-img-element */}
                        <img src={lightbox} alt="Фото этапа" className={styles.lightboxImg} />
                        <a href={lightbox} target="_blank" rel="noopener noreferrer" className={styles.link}>Открыть оригинал</a>
                    </>
                )}
            </Modal>
        </div>
    );
}
