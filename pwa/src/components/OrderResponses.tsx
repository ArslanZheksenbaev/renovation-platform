'use client';

import React, { useMemo, useState } from 'react';
import Link from 'next/link';
import { BadgeCheck, CheckCircle2, Star } from 'lucide-react';
import { Avatar } from '@/components/Avatar';
import { Button } from '@/components/Button';
import { Modal } from '@/components/Modal';
import { MilestoneSplitList, SplitShareBar } from '@/components/SplitProposal';
import { Badge, Banner, Card, Chips, Empty, StatusPill, Textarea } from '@/components/ui';
import { useRejectResponse, useSelectResponse } from '@/hooks/useResponses';
import { SPECIALIZATION_LABELS } from '@/types/brigade.types';
import type { Order, OrderResponse, OrderResponseItem } from '@/types/order.types';
import { formatDate, formatDateTime, formatPrice, plural } from '@/utils/format';
import { apiErrorMessage, sharePercent } from '@/utils/splitPolicy';
import styles from './OrderResponses.module.css';

function pct(amount: number, total: number): string {
    return `${sharePercent(amount, total).toLocaleString('ru-RU', { maximumFractionDigits: 1 })}%`;
}

function pluralYears(n: number): string {
    const m10 = n % 10;
    const m100 = n % 100;
    if (m10 === 1 && m100 !== 11) return 'год';
    if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return 'года';
    return 'лет';
}

/** Сравнение «было → стало» по этапам для отклика со своей разбивкой */
export function ResponseItemsCompare({ items, total }: { items: OrderResponseItem[]; total: number }) {
    return (
        <div className={styles.rows}>
            <SplitShareBar amounts={items.map((i) => i.amount)} total={total} />
            {items.map((item, i) => {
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
                            {amountChanged ? `${pct(item.oldAmount, total)} → ${pct(item.amount, total)}` : pct(item.amount, total)}
                            {dateChanged
                                ? ` · срок ${item.oldDueDate ? formatDate(item.oldDueDate) : '—'} → ${item.dueDate ? formatDate(item.dueDate) : '—'}`
                                : item.dueDate ? ` · срок ${formatDate(item.dueDate)}` : ''}
                        </span>
                    </div>
                );
            })}
        </div>
    );
}

/** Разбивка отклика: согласие с разбивкой заказчика или сравнение */
export function ResponseSplit({ response, order }: { response: OrderResponse; order: Pick<Order, 'milestones' | 'totalAmount'> }) {
    if (response.agreesWithCustomerSplit || response.items.length === 0) {
        return (
            <div className={styles.agree}>
                <CheckCircle2 size={18} /> Согласна с вашей разбивкой
            </div>
        );
    }
    return <ResponseItemsCompare items={response.items} total={order.totalAmount} />;
}

function ResponseCard({
    order,
    response,
    onSelect,
    onReject,
}: {
    order: Order;
    response: OrderResponse;
    onSelect?: (r: OrderResponse) => void;
    onReject?: (r: OrderResponse) => void;
}) {
    const b = response.brigade;
    const meta = [
        plural(b.reviewsCount, 'отзыв', 'отзыва', 'отзывов'),
        plural(b.totalOrders, 'заказ', 'заказа', 'заказов'),
        b.experienceYears ? `${b.experienceYears} ${pluralYears(b.experienceYears)} опыта` : null,
    ].filter(Boolean).join(' · ');
    const nameNode = (
        <>
            {b.fullName}
            {b.isVerified && <BadgeCheck size={16} className={styles.verified} aria-label="Верифицирована" />}
        </>
    );
    const archived = response.status !== 'PENDING';
    const canDecide = !archived && order.status === 'PUBLISHED';

    return (
        <article className={`${styles.card} ${response.stale && !archived ? styles.cardStale : ''}`}>
            <div className={styles.head}>
                <Avatar name={b.fullName} src={b.avatarUrl ?? undefined} size="md" />
                <div className={styles.headText}>
                    {b.profileId ? (
                        <Link href={`/brigades/${b.profileId}`} className={styles.name}>{nameNode}</Link>
                    ) : (
                        <span className={styles.name}>{nameNode}</span>
                    )}
                    <span className={styles.meta}>
                        <Star size={13} className={styles.star} /> {b.rating ? b.rating.toFixed(1).replace('.', ',') : '—'} · {meta}
                    </span>
                    {b.specializations.length > 0 && (
                        <div className={styles.tags}>
                            {b.specializations.slice(0, 4).map((s) => <Badge key={s} size="sm">{SPECIALIZATION_LABELS[s] ?? s}</Badge>)}
                        </div>
                    )}
                </div>
                <div className={styles.badges}>
                    {archived && <StatusPill kind="response" status={response.status} size="sm" />}
                    {response.stale && !archived && <Badge tone="warning" size="sm">Устарел</Badge>}
                </div>
            </div>

            {response.stale && !archived && (
                <span className={styles.reason}>
                    Вы изменили этапы после этого отклика. Выбрать бригаду можно, когда она обновит отклик.
                </span>
            )}

            <ResponseSplit response={response} order={order} />

            {response.comment && <div className={styles.comment}>{response.comment}</div>}
            {archived && response.decisionReason && <span className={styles.reason}>Причина: {response.decisionReason}</span>}

            <div className={styles.foot}>
                <span>
                    Откликнулась {formatDateTime(response.createdAt)}
                    {response.updatedAt && response.updatedAt !== response.createdAt ? ` · обновлён ${formatDateTime(response.updatedAt)}` : ''}
                </span>
                {canDecide && (
                    <div className={styles.actions}>
                        <Button size="sm" onClick={() => onSelect?.(response)} disabled={response.stale}>Выбрать эту бригаду</Button>
                        <Button size="sm" variant="secondary" onClick={() => onReject?.(response)}>Отклонить</Button>
                    </div>
                )}
            </div>
        </article>
    );
}

function sortActive(list: OrderResponse[]): OrderResponse[] {
    // Сначала согласные с разбивкой, затем по рейтингу; устаревшие в конце
    return [...list].sort((a, b) =>
        Number(a.stale) - Number(b.stale)
        || Number(b.agreesWithCustomerSplit) - Number(a.agreesWithCustomerSplit)
        || b.brigade.rating - a.brigade.rating);
}

/** Блок «Отклики» на странице опубликованного заказа (заказчик) */
export function OrderResponses({ order, responses, isLoading }: { order: Order; responses: OrderResponse[]; isLoading?: boolean }) {
    const select = useSelectResponse(order.id);
    const reject = useRejectResponse(order.id);
    const [tab, setTab] = useState<'active' | 'archive'>('active');
    const [toSelect, setToSelect] = useState<OrderResponse | null>(null);
    const [toReject, setToReject] = useState<OrderResponse | null>(null);
    const [reason, setReason] = useState('');
    const [error, setError] = useState('');

    const active = useMemo(() => sortActive(responses.filter((r) => r.status === 'PENDING')), [responses]);
    const archive = useMemo(
        () => responses.filter((r) => r.status !== 'PENDING')
            .sort((a, b) => +new Date(b.decidedAt ?? b.createdAt) - +new Date(a.decidedAt ?? a.createdAt)),
        [responses],
    );
    const shown = tab === 'active' ? active : archive;

    const doSelect = async () => {
        if (!toSelect) return;
        setError('');
        try {
            await select.mutateAsync(toSelect.id);
            setToSelect(null);
        } catch (err) {
            setToSelect(null);
            setError(apiErrorMessage(err, 'Не удалось выбрать бригаду. Обновите страницу и попробуйте ещё раз.'));
        }
    };

    const doReject = async () => {
        if (!toReject) return;
        setError('');
        try {
            await reject.mutateAsync({ responseId: toReject.id, reason: reason.trim() || undefined });
            setToReject(null);
            setReason('');
        } catch (err) {
            setToReject(null);
            setError(apiErrorMessage(err, 'Не удалось отклонить отклик.'));
        }
    };

    return (
        <Card
            title={`Отклики (${active.length})`}
            subtitle="Сравните бригады, разбивку и комментарии. После выбора заказ станет активным, остальные отклики закроются."
        >
            <span id="responses" />
            <Chips
                options={[
                    { value: 'active' as const, label: `Активные (${active.length})` },
                    { value: 'archive' as const, label: `Архив откликов (${archive.length})` },
                ]}
                value={tab}
                onChange={setTab}
            />
            {error && <Banner tone="danger">{error}</Banner>}
            {isLoading ? null : shown.length === 0 ? (
                <Empty
                    title={tab === 'active' ? 'Пока нет откликов' : 'Архив пуст'}
                    text={tab === 'active' ? 'Бригады вашего города и специализаций уже получили уведомление о заказе.' : undefined}
                />
            ) : (
                <div className={styles.list}>
                    {shown.map((r) => (
                        <ResponseCard
                            key={r.id}
                            order={order}
                            response={r}
                            onSelect={(x) => { setError(''); setToSelect(x); }}
                            onReject={(x) => { setError(''); setReason(''); setToReject(x); }}
                        />
                    ))}
                </div>
            )}

            <Modal isOpen={!!toSelect} onClose={() => setToSelect(null)} title="Выбрать эту бригаду?" size="md">
                {toSelect && (
                    <div className={styles.modalBody}>
                        <div className={styles.head}>
                            <Avatar name={toSelect.brigade.fullName} src={toSelect.brigade.avatarUrl ?? undefined} size="md" />
                            <div className={styles.headText}>
                                <span className={styles.name}>{toSelect.brigade.fullName}</span>
                                <span className={styles.meta}>
                                    Рейтинг {toSelect.brigade.rating ? toSelect.brigade.rating.toFixed(1).replace('.', ',') : '—'} · {toSelect.brigade.totalOrders} заказов
                                </span>
                            </div>
                        </div>
                        <strong>Итоговая разбивка оплаты</strong>
                        {toSelect.agreesWithCustomerSplit || toSelect.items.length === 0
                            ? <MilestoneSplitList order={order} />
                            : <ResponseItemsCompare items={toSelect.items} total={order.totalAmount} />}
                        <Banner tone="warning">
                            Остальные отклики будут закрыты, заказ перейдёт к договору.
                        </Banner>
                        <div className={styles.modalActions}>
                            <Button variant="secondary" onClick={() => setToSelect(null)} disabled={select.isPending}>Отмена</Button>
                            <Button onClick={doSelect} isLoading={select.isPending}>Выбрать бригаду</Button>
                        </div>
                    </div>
                )}
            </Modal>

            <Modal isOpen={!!toReject} onClose={() => setToReject(null)} title="Отклонить отклик?" size="sm">
                <div className={styles.modalBody}>
                    <p className="text-secondary">
                        {toReject?.brigade.fullName} получит уведомление. Откликнуться снова бригада сможет,
                        только если вы снимете заказ с публикации и опубликуете его заново.
                    </p>
                    <Textarea
                        label="Причина (необязательно)"
                        value={reason}
                        maxLength={500}
                        onChange={(e) => setReason(e.target.value)}
                    />
                    <div className={styles.modalActions}>
                        <Button variant="secondary" onClick={() => setToReject(null)} disabled={reject.isPending}>Не отклонять</Button>
                        <Button variant="danger" onClick={doReject} isLoading={reject.isPending}>Отклонить</Button>
                    </div>
                </div>
            </Modal>
        </Card>
    );
}
