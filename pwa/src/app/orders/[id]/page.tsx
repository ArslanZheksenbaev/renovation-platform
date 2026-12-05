'use client';

import React, { useState } from 'react';
import Link from 'next/link';
import { useParams, useRouter } from 'next/navigation';
import { ArrowLeft, BadgeCheck, FileText, Megaphone, MessageSquare, Pencil, RefreshCw, Star, Trash2, UserPlus, XCircle } from 'lucide-react';
import { Button } from '@/components/Button';
import { Avatar } from '@/components/Avatar';
import { Modal } from '@/components/Modal';
import { OrderDocuments } from '@/components/OrderDocuments';
import { OrderResponses } from '@/components/OrderResponses';
import { SplitProposalCard } from '@/components/SplitProposal';
import { Banner, Card, PageLoader, StatusPill, Stepper, Table, Textarea, cx, layout } from '@/components/ui';
import { useCancelOrder, useOrder, usePublishOrder, useUnpublishOrder } from '@/hooks/useOrders';
import { useOrderResponses } from '@/hooks/useResponses';
import { useChatSummary } from '@/hooks/useOrderChat';
import { useOrderPayments } from '@/hooks/usePayments';
import { useContracts, useCreateContract } from '@/hooks/useContracts';
import { useSplitPolicy, useSplitProposals } from '@/hooks/useSplitProposals';
import { ordersApi } from '@/api/orders.api';
import { useAuthStore } from '@/store/auth';
import { useOrderDraftStore } from '@/store/order-draft.store';
import { apiErrorMessage } from '@/utils/splitPolicy';
import { formatCountdown, formatDate, formatDateShort, formatPhone, formatPrice } from '@/utils/format';
import { nextAction, sortedMilestones } from '@/utils/orderInsights';
import type { Milestone, Order } from '@/types/order.types';
import type { StagePayment } from '@/types/payment.types';
import type { Contract } from '@/types/contract.types';
import styles from './order-detail.module.css';

const STEPS = ['Заказ', 'Бригада', 'Договор', 'Работы', 'Оплата', 'Завершён'];

function currentStep(order: Order, contract?: Contract, payments?: StagePayment[]): number {
    switch (order.status) {
        case 'DRAFT':
            return order.brigadeId ? 1 : 0;
        case 'PENDING_BRIGADE':
        case 'PUBLISHED':
            return 1;
        case 'ACTIVE':
            return contract?.status === 'FULLY_SIGNED' ? 3 : 2;
        case 'COMPLETED':
            return 6;
        default: {
            const ms = order.milestones ?? [];
            const allAccepted = ms.length > 0 && ms.every((m) => m.status === 'CONFIRMED');
            const unpaid = (payments ?? []).some((p) => p.status !== 'CONFIRMED');
            return allAccepted && unpaid ? 4 : 3;
        }
    }
}

const CONFIRMED_BY: Record<string, string> = {
    BRIGADE: 'бригадой',
    AUTO: 'автоматически',
    ADMIN: 'решением администратора',
    MIGRATION: 'при переносе данных',
};

function MilestoneSubline({ m }: { m: Milestone }) {
    if (m.status === 'SUBMITTED') {
        const left = formatCountdown(m.autoConfirmAt);
        return <span className={styles.subInfo}>{left ? `Автоприёмка через ${left}` : 'Ждёт проверки'}</span>;
    }
    if (m.status === 'REWORK') {
        return (
            <span className={styles.subDanger}>
                {m.disputeReason ? `«${m.disputeReason}»` : 'Нужна доработка'}
                {m.reworkDueAt ? ` · до ${formatDateShort(m.reworkDueAt)}` : ''}
            </span>
        );
    }
    if (m.status === 'DISPUTED') return <span className={styles.subDanger}>{m.disputeReason ? `Спор: «${m.disputeReason}»` : 'Открыт спор'}</span>;
    if (m.status === 'CONFIRMED' && m.confirmedAt) return <span className={styles.sub}>Принят {formatDateShort(m.confirmedAt)}</span>;
    return <span className={styles.sub}>{m.dueDate ? `до ${formatDateShort(m.dueDate)}` : 'Срок не указан'}</span>;
}

function milestoneAction(m: Milestone, role?: string, payment?: StagePayment): { label: string; primary: boolean; href?: string } {
    const base = `/orders/${m.orderId}/milestones/${m.id}`;
    if (role === 'CUSTOMER') {
        if (m.status === 'SUBMITTED') return { label: 'Проверить', primary: true };
        if (payment?.status === 'DUE') return { label: 'Оплатить', primary: true };
    }
    if (role === 'BRIGADE') {
        if (payment?.status === 'MARKED_PAID') return { label: 'Подтвердить оплату', primary: true };
        if (m.status === 'PENDING' || m.status === 'REWORK') return { label: 'Сдать этап', primary: false, href: `${base}/submit` };
    }
    return { label: 'Открыть', primary: false };
}

export default function OrderDetailPage() {
    const params = useParams();
    const router = useRouter();
    const orderId = params.id as string;
    const { user } = useAuthStore();
    const role = user?.role;
    const isCustomer = role === 'CUSTOMER';
    const isBrigade = role === 'BRIGADE';

    const { data: order, isLoading, isError, refetch } = useOrder(orderId);
    const { data: chat } = useChatSummary(orderId);
    const { data: payments } = useOrderPayments(orderId);
    const { data: contracts } = useContracts(order?.brigadeId ? orderId : null);
    const { data: proposals } = useSplitProposals(orderId, order?.status === 'PENDING_BRIGADE');
    const { data: policy } = useSplitPolicy();
    const responsesEnabled = policy?.responsesEnabled !== false;
    const { data: responses, isLoading: responsesLoading } = useOrderResponses(
        orderId,
        isCustomer && (order?.status === 'PUBLISHED' || order?.status === 'DRAFT'),
    );
    const publish = usePublishOrder();
    const unpublish = useUnpublishOrder();
    const cancel = useCancelOrder();
    const createContract = useCreateContract(orderId);

    const [showCancel, setShowCancel] = useState(false);
    const [showDelete, setShowDelete] = useState(false);
    const [showUnpublish, setShowUnpublish] = useState(false);
    const [cancelReason, setCancelReason] = useState('');
    const [actionError, setActionError] = useState('');
    const [deleting, setDeleting] = useState(false);

    if (isLoading) return <PageLoader />;

    if (isError || !order) {
        return (
            <div className="container">
                <Banner
                    tone="danger"
                    title="Не удалось загрузить заказ"
                    action={<Button size="sm" variant="secondary" onClick={() => refetch()} icon={<RefreshCw size={14} />}>Повторить</Button>}
                >
                    Заказ не найден или у вас нет к нему доступа.
                </Banner>
            </div>
        );
    }

    const milestones = sortedMilestones(order);
    const paymentList = payments?.payments ?? [];
    const paymentByMilestone = new Map(paymentList.map((p) => [p.milestoneId, p]));
    const contract = contracts?.[0];
    const step = currentStep(order, contract, paymentList);
    const accepted = milestones.filter((m) => m.status === 'CONFIRMED').length;
    const sum = (st: StagePayment['status']) => paymentList.filter((p) => p.status === st).reduce((s, p) => s + p.amount, 0);
    const hasDispute = milestones.some((m) => m.status === 'DISPUTED');
    const disputedIdx = milestones.findIndex((m) => m.status === 'DISPUTED');
    const contractSigned = contract?.status === 'FULLY_SIGNED';
    const latestProposal = order.status === 'PENDING_BRIGADE' ? proposals?.[0] : undefined;
    const visibleProposal = isCustomer
        ? latestProposal?.status === 'PENDING' && !latestProposal.stale ? latestProposal : undefined
        : isBrigade ? latestProposal : undefined;
    const action = nextAction(order, role, paymentList, {
        contractStatus: contracts ? (contract?.status ?? null) : undefined,
        pendingProposal: latestProposal?.status === 'PENDING' && !latestProposal.stale,
    });

    const canCancel = isCustomer && ['DRAFT', 'PUBLISHED', 'PENDING_BRIGADE', 'ACTIVE'].includes(order.status);
    const published = order.status === 'PUBLISHED';
    const responsesList = responses ?? [];
    const canPublish = isCustomer && order.status === 'DRAFT' && !order.brigadeId && responsesEnabled;

    const doPublish = async () => {
        setActionError('');
        try {
            await publish.mutateAsync(orderId);
        } catch (err) {
            setActionError(apiErrorMessage(err, 'Не удалось опубликовать заказ.'));
        }
    };

    const doUnpublish = async () => {
        setActionError('');
        try {
            await unpublish.mutateAsync(orderId);
        } catch (err) {
            setActionError(apiErrorMessage(err, 'Не удалось снять заказ с публикации.'));
        } finally {
            setShowUnpublish(false);
        }
    };

    const doCancel = async () => {
        setActionError('');
        try {
            await cancel.mutateAsync({ orderId, reason: cancelReason.trim() || undefined });
            setShowCancel(false);
        } catch (err) {
            setShowCancel(false);
            const e = err as { response?: { data?: { message?: string } } };
            setActionError(e?.response?.data?.message || 'Не удалось отменить заказ.');
        }
    };

    const doDelete = async () => {
        setDeleting(true);
        try {
            await ordersApi.delete(orderId);
            router.push('/orders');
        } catch {
            setActionError('Не удалось удалить черновик.');
            setShowDelete(false);
        } finally {
            setDeleting(false);
        }
    };

    return (
        <div className="container">
            <div className={styles.top}>
                <Link href="/orders" className={styles.back}>
                    <ArrowLeft size={16} /> {isCustomer ? 'Мои заказы' : 'Заказы'}
                </Link>

                {/* ── Header ── */}
                <section className={styles.header}>
                    <div className={styles.headerMain}>
                        <div className={styles.headerMeta}>
                            <span className="mono text-secondary">{contract?.number ?? `№ ${order.id.slice(0, 8).toUpperCase()}`}</span>
                            <StatusPill kind="order" status={order.status} size="sm" />
                            {hasDispute && order.status !== 'DISPUTED' && (
                                <span className={styles.disputeTag}>Спор по этапу {disputedIdx + 1}</span>
                            )}
                        </div>
                        <h1 className={styles.title}>{order.title}</h1>
                        <p className="text-secondary">
                            {[order.city, order.address].filter(Boolean).join(', ')} · создан {formatDate(order.createdAt)}
                        </p>
                    </div>
                    <div className={styles.headerSide}>
                        <span className={styles.amountLabel}>{contractSigned ? 'Общая сумма по договору' : 'Сумма заказа'}</span>
                        <span className={styles.amount}>{formatPrice(order.totalAmount)}</span>
                    </div>
                </section>

                {chat?.available && (
                    <Link href={`/orders/${orderId}/chat`} className={styles.chatLink}>
                        <MessageSquare size={18} />
                        <span className={styles.chatLinkText}>Переписка{chat.counterpart ? ` · ${chat.counterpart.name}` : ''}</span>
                        {chat.unreadCount > 0 && <span className={styles.chatBadge} aria-label={`Непрочитанных: ${chat.unreadCount}`}>{chat.unreadCount}</span>}
                    </Link>
                )}
            </div>

            {/* ── Banners ── */}
            {order.status === 'CANCELLED' && (
                <Banner tone="neutral" title={`Заказ отменён${order.cancelledAt ? ` ${formatDate(order.cancelledAt)}` : ''}`}>
                    {order.cancellationReason ? `Причина: ${order.cancellationReason}` : 'Причина не указана.'}
                </Banner>
            )}
            {published && (
                <Banner
                    tone={action?.tone ?? 'info'}
                    title={`Заказ опубликован${order.publicationExpiresAt ? ` до ${formatDate(order.publicationExpiresAt)}` : ''}${isCustomer ? ` · откликов: ${order.responsesCount ?? 0}` : ''}`}
                    action={isCustomer && (
                        <Button size="sm" variant="secondary" onClick={() => setShowUnpublish(true)}>Снять с публикации</Button>
                    )}
                >
                    {action?.text ?? 'Бригады видят заказ в ленте и могут откликнуться.'}
                </Banner>
            )}
            {action && !published && order.status !== 'CANCELLED' && (
                <Banner
                    tone={action.tone}
                    action={action.cta && <Button size="sm" href={action.href}>{action.cta}</Button>}
                >
                    {action.text}
                </Banner>
            )}
            {['ACTIVE', 'IN_PROGRESS'].includes(order.status) && contract && !contractSigned && (
                <Banner tone="warning">Сдача этапов будет доступна после того, как обе стороны подпишут договор.</Banner>
            )}
            {actionError && <Banner tone="danger">{actionError}</Banner>}

            {/* ── Lifecycle ── */}
            {order.status !== 'CANCELLED' && (
                <section className={styles.stepper}>
                    <Stepper
                        steps={STEPS.map((s, i) => {
                            if (i === 1 && published) return `Отклики (${order.responsesCount ?? responsesList.filter((r) => r.status === 'PENDING').length})`;
                            return i === 3 && milestones.length ? `${s} (${accepted}/${milestones.length})` : s;
                        })}
                        current={step}
                    />
                </section>
            )}

            {visibleProposal && <SplitProposalCard order={order} proposal={visibleProposal} role={role} />}

            {isCustomer && (published || (order.status === 'DRAFT' && responsesList.length > 0)) && (
                <OrderResponses order={order} responses={responsesList} isLoading={responsesLoading} />
            )}

            {/* ── Parties / contract / payments ── */}
            <section className={layout.grid3}>
                <Card title="Стороны заказа" compact className={styles.infoCard}>
                    <div className={styles.row}>
                        <span className="text-secondary">Заказчик</span>
                        <span className={styles.strong}>{order.customerName ?? '—'}</span>
                    </div>
                    <div className={styles.partyRow}>
                        {order.brigadeName ? (
                            <>
                                <Avatar name={order.brigadeName} size="md" />
                                <div className={styles.partyText}>
                                    <span className={styles.strong}>
                                        {order.brigadeName} <BadgeCheck size={15} className={styles.verified} />
                                    </span>
                                    <span className="text-secondary">Бригада</span>
                                </div>
                            </>
                        ) : (
                            <span className="text-secondary">Бригада ещё не назначена</span>
                        )}
                    </div>
                    {contractSigned && (isCustomer ? contract?.brigadePhone : contract?.customerPhone) && (
                        <p className="mono text-secondary">
                            Тел.: {formatPhone((isCustomer ? contract?.brigadePhone : contract?.customerPhone) as string)}
                        </p>
                    )}
                </Card>

                <Card compact className={styles.infoCard}>
                    <div className={styles.cardHead}>
                        <h2 className={styles.cardTitle}>Договор</h2>
                        {contract && <StatusPill kind="contract" status={contract.status} size="sm" />}
                    </div>
                    {contract ? (
                        <>
                            <p className="mono">{contract.number} · Ревизия {contract.revision}</p>
                            <p className="text-secondary">
                                {contractSigned
                                    ? `Подписан SMS-кодом обеими сторонами${contract.brigadeSignedAt && contract.customerSignedAt ? ` ${formatDateShort([contract.brigadeSignedAt, contract.customerSignedAt].sort()[1])}` : ''}`
                                    : contract.status === 'PENDING_FILLING'
                                        ? 'Стороны согласуют условия договора'
                                        : 'Договор готов к подписи SMS-кодом'}
                            </p>
                        </>
                    ) : (
                        <p className="text-secondary">
                            {order.status === 'ACTIVE'
                                ? 'Бригада приняла заказ — можно создать договор.'
                                : 'Договор создаётся после того, как бригада примет заказ.'}
                        </p>
                    )}
                    {order.brigadeId && ['ACTIVE', 'IN_PROGRESS', 'DISPUTED', 'COMPLETED'].includes(order.status) && (
                        contract ? (
                            <Button href={`/orders/${orderId}/contract`} icon={<FileText size={16} />} className={styles.cardButton}>
                                Открыть договор
                            </Button>
                        ) : (
                            // Создаём черновик сразу, а не отправляем на страницу с ещё одной кнопкой «Создать договор»
                            <Button
                                icon={<FileText size={16} />}
                                className={styles.cardButton}
                                isLoading={createContract.isPending}
                                onClick={async () => {
                                    setActionError('');
                                    try {
                                        await createContract.mutateAsync();
                                        router.push(`/orders/${orderId}/contract`);
                                    } catch (err) {
                                        const e = err as { response?: { data?: { message?: string } } };
                                        setActionError(e?.response?.data?.message || 'Не удалось создать договор.');
                                    }
                                }}
                            >
                                Создать договор
                            </Button>
                        )
                    )}
                </Card>

                <Card title="Сводка оплат (напрямую)" compact className={styles.infoCard}>
                    <div className={styles.row}>
                        <span className="text-secondary">Принято этапов:</span>
                        <span className={cx(styles.strong, 'tabular')}>{accepted} из {milestones.length}</span>
                    </div>
                    <div className={styles.row}>
                        <span className="text-secondary">Подтверждено бригадой:</span>
                        <span className={cx(styles.strong, styles.success, 'tabular')}>{formatPrice(sum('CONFIRMED'))}</span>
                    </div>
                    <div className={styles.row}>
                        <span className="text-secondary">Ждёт подтверждения:</span>
                        <span className={cx(styles.strong, styles.info, 'tabular')}>{formatPrice(sum('MARKED_PAID'))}</span>
                    </div>
                    <div className={styles.row}>
                        <span className="text-secondary">К оплате:</span>
                        <span className={cx(styles.strong, styles.warning, 'tabular')}>{formatPrice(sum('DUE'))}</span>
                    </div>
                    <p className={styles.note}>Оплата переводится напрямую бригаде по её реквизитам.</p>
                </Card>
            </section>

            {/* ── Milestones ── */}
            <Card flush>
                <div className={styles.tableHead}>
                    <h2 className={styles.sectionTitle}>Этапы заказа ({milestones.length})</h2>
                    <span className="text-secondary">Нажмите на этап для приёмки, фотоотчёта и оплаты</span>
                </div>
                {milestones.length === 0 ? (
                    <p className={styles.emptyRow}>Этапы ещё не заданы.</p>
                ) : (
                    <Table clickable>
                        <thead>
                            <tr>
                                <th>№</th>
                                <th>Этап и срок</th>
                                <th className={layout.num}>Сумма</th>
                                <th>Статус этапа</th>
                                <th>Оплата</th>
                                <th className={layout.num}>Действия</th>
                            </tr>
                        </thead>
                        <tbody>
                            {milestones.map((m, i) => {
                                const p = paymentByMilestone.get(m.id);
                                const act = milestoneAction(m, role, p);
                                const href = act.href ?? `/orders/${orderId}/milestones/${m.id}`;
                                return (
                                    <tr key={m.id} className={act.primary ? styles.rowHighlight : ''} onClick={() => router.push(href)}>
                                        <td className="mono tabular">{i + 1}</td>
                                        <td>
                                            <div className={styles.strong}>{m.title}</div>
                                            <MilestoneSubline m={m} />
                                        </td>
                                        <td className={cx(layout.num, styles.strong)}>{formatPrice(m.amount)}</td>
                                        <td><StatusPill kind="milestone" status={m.status} size="sm" /></td>
                                        <td>
                                            {p ? (
                                                <span title={p.confirmedBy ? `Подтверждено ${CONFIRMED_BY[p.confirmedBy] ?? ''}` : undefined}>
                                                    <StatusPill kind="payment" status={p.status} size="sm" />
                                                </span>
                                            ) : <span className="text-muted">—</span>}
                                        </td>
                                        <td className={layout.num} onClick={(e) => e.stopPropagation()}>
                                            <Button size="sm" variant={act.primary ? 'primary' : 'ghost'} href={href}>{act.label}</Button>
                                        </td>
                                    </tr>
                                );
                            })}
                        </tbody>
                    </Table>
                )}
            </Card>

            {/* ── Documents ── */}
            {order.brigadeId && <OrderDocuments orderId={orderId} />}

            {/* ── Actions ── */}
            {(isCustomer || isBrigade) && (
                <section className={styles.actions}>
                    {isCustomer && order.status === 'DRAFT' && (
                        <>
                            {canPublish && (
                                <Button onClick={doPublish} isLoading={publish.isPending} icon={<Megaphone size={16} />}>Опубликовать для откликов</Button>
                            )}
                            <Button variant={canPublish ? 'secondary' : 'primary'} href={`/brigades?assign=${orderId}`} icon={<UserPlus size={16} />}>Назначить бригаду</Button>
                            <Button variant="secondary" href={`/orders/new?edit=${orderId}`} icon={<Pencil size={16} />}>Редактировать</Button>
                            <Button variant="danger" onClick={() => setShowDelete(true)} icon={<Trash2 size={16} />}>Удалить черновик</Button>
                        </>
                    )}
                    {isBrigade && order.status === 'PENDING_BRIGADE' && (
                        <>
                            <Button href={`/orders/${orderId}/accept`}>Рассмотреть заказ</Button>
                            <Button variant="secondary" href={`/orders/${orderId}/reject`}>Отказаться</Button>
                        </>
                    )}
                    {isCustomer && published && (
                        <Button
                            variant="secondary"
                            icon={<Pencil size={16} />}
                            onClick={() => { useOrderDraftStore.getState().reset(); router.push(`/orders/new?edit=${orderId}`); }}
                        >
                            Изменить этапы
                        </Button>
                    )}
                    {isCustomer && order.status === 'COMPLETED' && (
                        <Button variant="accent" href={`/orders/${orderId}/review`} icon={<Star size={16} />}>Оставить отзыв</Button>
                    )}
                    {canCancel && order.status !== 'DRAFT' && (
                        <Button variant="secondary" onClick={() => setShowCancel(true)} icon={<XCircle size={16} />}>Отменить заказ</Button>
                    )}
                </section>
            )}

            <Modal isOpen={showCancel} onClose={() => setShowCancel(false)} title="Отменить заказ?" size="sm">
                <p className="text-secondary">
                    Заказ перейдёт в статус «Отменён». Отменить заказ с уже принятыми этапами нельзя.
                </p>
                <Textarea
                    label="Причина (необязательно)"
                    value={cancelReason}
                    maxLength={1000}
                    onChange={(e) => setCancelReason(e.target.value)}
                />
                <div className={styles.modalActions}>
                    <Button variant="secondary" onClick={() => setShowCancel(false)} disabled={cancel.isPending}>Не отменять</Button>
                    <Button variant="danger" onClick={doCancel} isLoading={cancel.isPending}>Отменить заказ</Button>
                </div>
            </Modal>

            <Modal isOpen={showUnpublish} onClose={() => setShowUnpublish(false)} title="Снять заказ с публикации?" size="sm">
                <p className="text-secondary">
                    Заказ вернётся в черновик и пропадёт из ленты. Все активные отклики будут закрыты, бригады получат уведомление.
                    Опубликовать заказ можно снова — бригады откликнутся заново.
                </p>
                <div className={styles.modalActions}>
                    <Button variant="secondary" onClick={() => setShowUnpublish(false)} disabled={unpublish.isPending}>Оставить</Button>
                    <Button variant="danger" onClick={doUnpublish} isLoading={unpublish.isPending}>Снять с публикации</Button>
                </div>
            </Modal>

            <Modal isOpen={showDelete} onClose={() => setShowDelete(false)} title="Удалить черновик?" size="sm">
                <p className="text-secondary">Черновик и его этапы будут удалены без возможности восстановления.</p>
                <div className={styles.modalActions}>
                    <Button variant="secondary" onClick={() => setShowDelete(false)} disabled={deleting}>Оставить</Button>
                    <Button variant="danger" onClick={doDelete} isLoading={deleting}>Удалить</Button>
                </div>
            </Modal>
        </div>
    );
}
