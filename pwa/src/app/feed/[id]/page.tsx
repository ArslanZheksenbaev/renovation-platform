'use client';

import React, { useState } from 'react';
import Link from 'next/link';
import { useParams } from 'next/navigation';
import { ArrowLeft, CheckCircle2, RefreshCw } from 'lucide-react';
import { Button } from '@/components/Button';
import { Modal } from '@/components/Modal';
import { isNotVerifiedError, NotVerifiedBanner } from '@/components/NotVerifiedBanner';
import { ResponseSplit } from '@/components/OrderResponses';
import { MilestoneSplitList, SplitProposalForm, type SplitFormPayload } from '@/components/SplitProposal';
import { Badge, Banner, Card, PageHeader, PageLoader, StatusPill, Textarea, layout } from '@/components/ui';
import { useFeedDetail, useRespond, useWithdrawResponse } from '@/hooks/useResponses';
import { SPECIALIZATION_LABELS } from '@/types/brigade.types';
import type { OrderFeedDetail } from '@/types/order.types';
import { formatDate, formatPrice } from '@/utils/format';
import { apiErrorMessage } from '@/utils/splitPolicy';
import styles from '../feed.module.css';

/** Форма отклика: согласие с разбивкой или своя разбивка; создаёт, обновляет и отзывает отклик */
function ResponseForm({ detail }: { detail: OrderFeedDetail }) {
    const mine = detail.myResponse;
    const respond = useRespond(detail.id);
    const withdraw = useWithdrawResponse(detail.id);
    const editing = mine?.status === 'PENDING';
    const initiallyCustom = !!mine && editing && !mine.agreesWithCustomerSplit && mine.items.length > 0;

    const [custom, setCustom] = useState(initiallyCustom);
    const [comment, setComment] = useState(editing ? (mine?.comment ?? '') : '');
    const [error, setError] = useState('');
    const [notice, setNotice] = useState('');
    const [confirmWithdraw, setConfirmWithdraw] = useState(false);

    const splitOrder = {
        id: detail.id,
        totalAmount: detail.totalAmount,
        milestonesRevision: detail.milestonesRevision,
        milestones: detail.milestones,
    };

    const send = async (payload: Pick<SplitFormPayload, 'items' | 'comment'> | null) => {
        await respond.mutateAsync({
            baseRevision: detail.milestonesRevision,
            items: payload?.items ?? null,
            comment: (payload ? payload.comment : comment.trim()) || null,
        });
        setNotice(editing ? 'Отклик обновлён.' : 'Отклик отправлен. Заказчик получит уведомление.');
    };

    const sendAgree = async () => {
        setError('');
        setNotice('');
        try {
            await send(null);
        } catch (err) {
            setError(apiErrorMessage(err, 'Не удалось отправить отклик. Попробуйте позже.'));
        }
    };

    const doWithdraw = async () => {
        setError('');
        setNotice('');
        try {
            await withdraw.mutateAsync();
            setNotice('Отклик отозван.');
        } catch (err) {
            setError(apiErrorMessage(err, 'Не удалось отозвать отклик.'));
        } finally {
            setConfirmWithdraw(false);
        }
    };

    return (
        <div className={styles.form}>
            {notice && <Banner tone="success">{notice}</Banner>}
            {error && <Banner tone="danger">{error}</Banner>}

            <div className={styles.modeSwitch}>
                <Button fullWidth variant={custom ? 'secondary' : 'primary'} onClick={() => setCustom(false)}>
                    Согласна с разбивкой заказчика
                </Button>
                <Button fullWidth variant={custom ? 'primary' : 'secondary'} onClick={() => setCustom(true)} disabled={detail.milestones.length < 2}>
                    Предложить свою разбивку
                </Button>
            </div>

            {custom ? (
                <SplitProposalForm
                    key={`custom-${detail.milestonesRevision}`}
                    order={splitOrder}
                    hideCancel
                    title="Ваша разбивка оплаты"
                    subtitle="Общая сумма заказа и состав этапов не меняются — только распределение денег и сроки. Если заказчик выберет вас, этапы изменятся по вашему отклику."
                    submitLabel={editing ? 'Обновить отклик' : 'Откликнуться'}
                    initialItems={initiallyCustom ? mine?.items : undefined}
                    initialComment={comment}
                    onCommentChange={setComment}
                    onSubmit={async (payload) => { setNotice(''); await send(payload); }}
                    onDone={() => undefined}
                    onCancel={() => setCustom(false)}
                />
            ) : (
                <>
                    <MilestoneSplitList order={splitOrder} />
                    <Textarea
                        label="Комментарий заказчику"
                        value={comment}
                        maxLength={1000}
                        onChange={(e) => setComment(e.target.value)}
                        placeholder="Опыт, материалы, когда готовы начать"
                        hint={`${comment.length} / 1000`}
                    />
                    <Button fullWidth size="lg" onClick={sendAgree} isLoading={respond.isPending}>
                        {editing ? 'Обновить отклик' : 'Откликнуться'}
                    </Button>
                </>
            )}

            {editing && (
                <Button fullWidth variant="ghost" onClick={() => setConfirmWithdraw(true)} disabled={respond.isPending}>
                    Отозвать отклик
                </Button>
            )}

            <Modal isOpen={confirmWithdraw} onClose={() => setConfirmWithdraw(false)} title="Отозвать отклик?" size="sm">
                <p className="text-secondary">Заказчик больше не увидит ваш отклик. Откликнуться на заказ можно будет снова.</p>
                <div className={styles.actions}>
                    <Button variant="danger" onClick={doWithdraw} isLoading={withdraw.isPending}>Отозвать</Button>
                    <Button variant="ghost" onClick={() => setConfirmWithdraw(false)} disabled={withdraw.isPending}>Не отзывать</Button>
                </div>
            </Modal>
        </div>
    );
}

export default function FeedDetailPage() {
    const params = useParams();
    const id = params.id as string;
    const { data: detail, isLoading, isError, error, refetch } = useFeedDetail(id);

    if (isLoading) return <PageLoader />;
    if (isError || !detail) {
        if (isNotVerifiedError(error)) return <div className="container"><NotVerifiedBanner /></div>;
        return (
            <div className="container">
                <Banner
                    tone="danger"
                    title="Заказ недоступен"
                    action={<Button size="sm" variant="secondary" onClick={() => refetch()} icon={<RefreshCw size={14} />}>Повторить</Button>}
                >
                    Заказ не найден, снят с публикации или у вас нет к нему доступа.
                </Banner>
            </div>
        );
    }

    const mine = detail.myResponse;
    const published = detail.status === 'PUBLISHED';
    // Отклонённая бригада может откликнуться только после новой публикации заказа
    const rejectedThisPublication = mine?.status === 'REJECTED'
        && (!detail.publishedAt || !mine.decidedAt || new Date(mine.decidedAt) >= new Date(detail.publishedAt));
    const hasPending = mine?.status === 'PENDING';
    const limitReached = !detail.responsesOpen && !hasPending;
    const canRespond = published && !rejectedThisPublication && mine?.status !== 'SELECTED' && !limitReached;
    const milestones = [...detail.milestones].sort((a, b) => a.sortOrder - b.sortOrder);

    return (
        <div className="container">
            <Link href="/feed" className={styles.back}><ArrowLeft size={16} /> К ленте заказов</Link>
            <PageHeader
                title={detail.title}
                subtitle={`${detail.city} · ${detail.publishedAt ? `опубликован ${formatDate(detail.publishedAt)}` : ''}${detail.publicationExpiresAt ? ` · до ${formatDate(detail.publicationExpiresAt)}` : ''}`}
                meta={<StatusPill kind="order" status={detail.status} size="sm" />}
            />

            {hasPending && mine?.stale && (
                <Banner tone="warning" title="Заказчик изменил этапы">
                    Обновите отклик: проверьте новые суммы и сроки и отправьте его снова. Пока этого не сделано, заказчик не может вас выбрать.
                </Banner>
            )}
            {mine?.status === 'SELECTED' && (
                <Banner tone="success" title="Вас выбрали исполнителем" action={<Button size="sm" href={`/orders/${detail.id}`}>К заказу</Button>}>
                    Заказ перешёл к вам: проверьте адрес и переходите к договору.
                </Banner>
            )}
            {rejectedThisPublication && (
                <Banner tone="danger" title="Заказчик отклонил ваш отклик">
                    {mine?.decisionReason ? `Причина: ${mine.decisionReason}` : 'Причина не указана.'}
                </Banner>
            )}
            {mine && !hasPending && !rejectedThisPublication && mine.status !== 'SELECTED' && (
                <Banner tone="neutral" title={<StatusPill kind="response" status={mine.status} size="sm" />}>
                    {mine.decisionReason ?? (published ? 'Вы можете откликнуться снова.' : 'Заказ больше не принимает отклики.')}
                </Banner>
            )}
            {!published && !mine && <Banner tone="neutral">Заказ снят с публикации и не принимает отклики.</Banner>}
            {limitReached && <Banner tone="neutral" title="Набор откликов закрыт">На этот заказ уже набрано максимальное число откликов.</Banner>}

            <div className={layout.sidebar}>
                <div className={layout.stackLg}>
                    <Card title="О заказе">
                        {detail.description && <p className="text-secondary">{detail.description}</p>}
                        <div className={styles.tags}>
                            {detail.specializations.map((s) => <Badge key={s} size="sm">{SPECIALIZATION_LABELS[s] ?? s}</Badge>)}
                        </div>
                        <div className={styles.row}>
                            <span className="text-secondary">Общая сумма</span>
                            <span className={styles.strong}>{formatPrice(detail.totalAmount)}</span>
                        </div>
                        <div className={styles.row}>
                            <span className="text-secondary">Заказчик</span>
                            <span className={styles.strong}>
                                {detail.customer.firstName} · на платформе с {formatDate(detail.customer.memberSince)} · завершено заказов: {detail.customer.completedOrders}
                            </span>
                        </div>
                        <div className={styles.row}>
                            <span className="text-secondary">Откликов</span>
                            <span className={styles.strong}>{detail.responsesCount}</span>
                        </div>
                        <p className={styles.meta}>Точный адрес объекта станет виден после того, как заказчик выберет вас.</p>
                    </Card>

                    <Card title={`Этапы и критерии приёмки (${milestones.length})`}>
                        {milestones.map((m, i) => {
                            const criteria = (m.criteria ?? []).filter((c) => c.state === 'ACTIVE');
                            return (
                                <div key={m.id} className={styles.stage}>
                                    <div className={styles.stageHead}>
                                        <span>{i + 1}. {m.title}</span>
                                        <span>{formatPrice(m.amount)}</span>
                                    </div>
                                    {m.description && <span className={styles.meta}>{m.description}</span>}
                                    <span className={styles.meta}>{m.dueDate ? `Срок до ${formatDate(m.dueDate)}` : 'Срок не указан'}</span>
                                    {criteria.length > 0 && (
                                        <ul className={styles.criteria}>
                                            {criteria.map((c) => <li key={c.id}>{c.text}{c.photoRequired ? ' — нужно фото' : ''}</li>)}
                                        </ul>
                                    )}
                                </div>
                            );
                        })}
                    </Card>

                    {mine && (
                        <Card title="Ваш отклик" icon={<CheckCircle2 size={20} />} actions={<StatusPill kind="response" status={mine.status} size="sm" />}>
                            <ResponseSplit response={mine} order={{ milestones: detail.milestones, totalAmount: detail.totalAmount }} />
                            {mine.comment && <p className="text-secondary">{mine.comment}</p>}
                        </Card>
                    )}
                </div>

                <aside className={layout.sticky}>
                    {canRespond ? (
                        <Card title={hasPending ? 'Обновить отклик' : 'Откликнуться на заказ'}>
                            <ResponseForm key={detail.milestonesRevision} detail={detail} />
                        </Card>
                    ) : (
                        <Card title="Отклик">
                            <p className="text-secondary">
                                {mine?.status === 'SELECTED' ? 'Вы выбраны исполнителем.' : 'Сейчас откликнуться на этот заказ нельзя.'}
                            </p>
                            <Button fullWidth variant="secondary" href="/responses">Мои отклики</Button>
                        </Card>
                    )}
                </aside>
            </div>
        </div>
    );
}
