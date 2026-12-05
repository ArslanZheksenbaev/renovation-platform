'use client';

import React, { useState } from 'react';
import { CheckCircle2, Clock, Receipt, Upload, XCircle } from 'lucide-react';
import { Button } from '@/components/Button';
import { Modal } from '@/components/Modal';
import { Banner, Card, CopyButton, StatusPill, Textarea } from '@/components/ui';
import { paymentsApi } from '@/api/payments.api';
import { useConfirmPayment, useDisputePayment, useMarkPaid } from '@/hooks/usePayments';
import { formatCountdown, formatDateTime, formatPhone, formatPrice } from '@/utils/format';
import {
    PAYMENT_METHOD_LABELS,
    SELECTABLE_PAYMENT_METHODS,
    type PaymentMethod,
    type StagePayment,
} from '@/types/payment.types';
import { useNow } from '@/hooks/useNow';
import { track } from '@/lib/analytics/analytics';
import { amountBucket } from '@/lib/analytics/events';
import styles from './PaymentBlock.module.css';

interface PaymentBlockProps {
    orderId: string;
    payment: StagePayment;
    role?: 'CUSTOMER' | 'BRIGADE' | 'ADMIN' | string;
    /** Сумма неоплаченных предыдущих этапов (предупреждение для бригады) */
    unpaidBefore?: number;
    /** Сумма этапа по договору: если решение по спору её изменило, показываем обе */
    contractAmount?: number;
}

const MAX_RECEIPT_BYTES = 10 * 1024 * 1024;
const RECEIPT_TYPES = ['image/jpeg', 'image/png', 'application/pdf'];

const CONFIRMED_BY: Record<string, string> = {
    BRIGADE: 'бригадой',
    AUTO: 'автоматически через 7 дней',
    ADMIN: 'решением администратора',
    MIGRATION: 'при переносе данных',
};

function errorMessage(err: unknown, fallback: string): string {
    const e = err as { response?: { data?: { message?: string } } };
    return e?.response?.data?.message || fallback;
}

/** Блок «Оплата этапа»: статус, сумма, реквизиты и действия по роли (прямая оплата, ТЗ-1) */
export function PaymentBlock({ orderId, payment, role, unpaidBefore = 0, contractAmount }: PaymentBlockProps) {
    const isCustomer = role === 'CUSTOMER';
    const isBrigade = role === 'BRIGADE';

    const markPaid = useMarkPaid(orderId);
    const confirm = useConfirmPayment(orderId);
    const dispute = useDisputePayment(orderId);

    const [showPaidModal, setShowPaidModal] = useState(false);
    const [showDisputeModal, setShowDisputeModal] = useState(false);
    const [method, setMethod] = useState<PaymentMethod>('KASPI_TRANSFER');
    const [receipt, setReceipt] = useState<File | null>(null);
    const [reason, setReason] = useState('');
    const [error, setError] = useState('');

    const now = useNow();
    const requisites = payment.brigadeRequisites;
    const autoLeft = formatCountdown(payment.autoConfirmAt, now);
    const amountChanged = contractAmount != null && contractAmount !== payment.amount;
    const dueDays = payment.dueAt ? Math.floor((now - new Date(payment.dueAt).getTime()) / 86_400_000) : 0;

    const openReceipt = async () => {
        try {
            const url = await paymentsApi.getReceiptUrl(orderId, payment.milestoneId);
            window.open(url, '_blank', 'noopener,noreferrer');
        } catch (err) {
            setError(errorMessage(err, 'Не удалось открыть чек'));
        }
    };

    const onReceiptChange = (e: React.ChangeEvent<HTMLInputElement>) => {
        const file = e.target.files?.[0] ?? null;
        setError('');
        if (file && (!RECEIPT_TYPES.includes(file.type) || file.size > MAX_RECEIPT_BYTES)) {
            setError('Чек: JPEG, PNG или PDF до 10 МБ');
            setReceipt(null);
            return;
        }
        setReceipt(file);
    };

    const submitPaid = async () => {
        setError('');
        try {
            await markPaid.mutateAsync({
                milestoneId: payment.milestoneId,
                method,
                receipt,
            });
            setShowPaidModal(false);
        } catch (err) {
            setError(errorMessage(err, 'Не удалось отметить оплату'));
        }
    };

    const submitConfirm = async () => {
        setError('');
        try {
            await confirm.mutateAsync(payment.milestoneId);
            track({ name: 'payment_confirm', amount_bucket: amountBucket(payment.amount) });
        } catch (err) {
            setError(errorMessage(err, 'Не удалось подтвердить получение'));
        }
    };

    const submitDispute = async () => {
        if (!reason.trim()) {
            setError('Опишите, что произошло');
            return;
        }
        setError('');
        try {
            await dispute.mutateAsync({ milestoneId: payment.milestoneId, reason: reason.trim() });
            setShowDisputeModal(false);
        } catch (err) {
            setError(errorMessage(err, 'Не удалось открыть спор'));
        }
    };

    return (
        <Card
            title="Оплата этапа"
            actions={<StatusPill kind="payment" status={payment.status} size="sm" />}
        >
            <div className={styles.amountRow}>
                <span className="text-secondary">{amountChanged ? 'К оплате' : 'Сумма'}</span>
                <span className={styles.amount}>{formatPrice(payment.amount)}</span>
            </div>
            {amountChanged && (
                <Banner tone="info">
                    Сумма по договору {formatPrice(contractAmount)} изменена решением по спору — к оплате {formatPrice(payment.amount)}.
                </Banner>
            )}

            {(payment.method || payment.markedPaidAt || payment.hasReceipt || payment.confirmedAt) && (
                <div className={styles.details}>
                    {payment.method && (
                        <div className={styles.detail}>
                            <span className="text-secondary">Способ перевода:</span>
                            <span className={styles.strong}>{PAYMENT_METHOD_LABELS[payment.method]} (напрямую)</span>
                        </div>
                    )}
                    {payment.markedPaidAt && (
                        <div className={styles.detail}>
                            <span className="text-secondary">Отмечено заказчиком:</span>
                            <span className="tabular">{formatDateTime(payment.markedPaidAt)}</span>
                        </div>
                    )}
                    {payment.hasReceipt && (
                        <div className={styles.detail}>
                            <span className="text-secondary">Чек:</span>
                            <button type="button" className={styles.link} onClick={openReceipt}>
                                <Receipt size={14} /> Открыть чек
                            </button>
                        </div>
                    )}
                    {payment.status === 'CONFIRMED' && payment.confirmedAt && (
                        <div className={styles.detail}>
                            <span className="text-secondary">Получено:</span>
                            <span className="tabular">
                                {formatDateTime(payment.confirmedAt)}
                                {payment.confirmedBy ? ` · ${CONFIRMED_BY[payment.confirmedBy] ?? ''}` : ''}
                            </span>
                        </div>
                    )}
                </div>
            )}

            {payment.status === 'NOT_DUE' && (
                <p className="text-secondary">Оплата станет доступна после приёмки этапа.</p>
            )}

            {isBrigade && unpaidBefore > 0 && (
                <Banner tone="warning">Предыдущие этапы ещё не оплачены: {formatPrice(unpaidBefore)}.</Banner>
            )}

            {/* Заказчик, DUE: реквизиты + «Оплатил» */}
            {isCustomer && payment.status === 'DUE' && (
                <>
                    <p className="text-secondary">
                        Переведите {formatPrice(payment.amount)} бригаде напрямую и нажмите «Оплатил». Платформа не
                        принимает деньги — она только фиксирует факт оплаты.
                    </p>
                    {requisites?.kaspiPhone || requisites?.iban ? (
                        <div className={styles.requisites}>
                            {requisites.kaspiPhone && (
                                <div className={styles.requisite}>
                                    <div>
                                        <span className={styles.reqLabel}>Kaspi-перевод по номеру</span>
                                        <span className="mono">{formatPhone(requisites.kaspiPhone)}</span>
                                    </div>
                                    <CopyButton value={requisites.kaspiPhone} />
                                </div>
                            )}
                            {requisites.iban && (
                                <div className={styles.requisite}>
                                    <div>
                                        <span className={styles.reqLabel}>IBAN</span>
                                        <span className="mono">{requisites.iban}</span>
                                    </div>
                                    <CopyButton value={requisites.iban} />
                                </div>
                            )}
                        </div>
                    ) : (
                        <Banner tone="neutral">Бригада ещё не указала реквизиты. Уточните их у бригады.</Banner>
                    )}
                    {dueDays >= 3 && <Banner tone="warning">Оплата ждёт уже {dueDays} дн.</Banner>}
                    <Button fullWidth onClick={() => { setError(''); setShowPaidModal(true); }} icon={<CheckCircle2 size={18} />}>
                        Оплатил
                    </Button>
                </>
            )}

            {isBrigade && payment.status === 'DUE' && (
                <p className="text-secondary">Этап принят — ждём оплату от заказчика.</p>
            )}

            {payment.status === 'MARKED_PAID' && autoLeft && (
                <Banner tone="info" icon={<Clock size={18} />}>
                    <span className="tabular">Автоподтверждение через {autoLeft}</span>
                </Banner>
            )}

            {isCustomer && payment.status === 'MARKED_PAID' && (
                <p className="text-secondary">Ждём подтверждения получения от бригады.</p>
            )}

            {/* Бригада, MARKED_PAID: «Получили» / «Не получили» */}
            {isBrigade && payment.status === 'MARKED_PAID' && (
                <div className={styles.actions}>
                    <Button onClick={submitConfirm} isLoading={confirm.isPending} className={styles.success} icon={<CheckCircle2 size={18} />}>
                        Получили
                    </Button>
                    <Button
                        variant="danger"
                        onClick={() => { setError(''); setShowDisputeModal(true); }}
                        disabled={confirm.isPending}
                        icon={<XCircle size={18} />}
                    >
                        Не получили
                    </Button>
                </div>
            )}

            {payment.status === 'DISPUTED' && (
                <Banner tone="danger">Открыт спор по оплате. Решение примет администратор после переговоров сторон.</Banner>
            )}

            {error && !showPaidModal && !showDisputeModal && <Banner tone="danger">{error}</Banner>}

            {/* Модалка «Оплатил» */}
            <Modal isOpen={showPaidModal} onClose={() => setShowPaidModal(false)} title="Отметить оплату">
                <div className={styles.label}>Способ оплаты</div>
                <div className={styles.methods} role="radiogroup">
                    {SELECTABLE_PAYMENT_METHODS.map((m) => (
                        <label key={m} className={`${styles.method} ${method === m ? styles.methodActive : ''}`}>
                            <input type="radio" name="method" value={m} checked={method === m} onChange={() => setMethod(m)} />
                            {PAYMENT_METHOD_LABELS[m]}
                        </label>
                    ))}
                </div>

                <label className={styles.drop}>
                    <Upload size={24} />
                    <span className={styles.strong}>{receipt ? receipt.name : 'Прикрепите чек перевода (желательно)'}</span>
                    <span className="text-secondary">JPEG, PNG или PDF до 10 МБ · чек попадёт в пакет документов</span>
                    <input type="file" accept="image/jpeg,image/png,application/pdf" onChange={onReceiptChange} />
                </label>

                {error && <Banner tone="danger">{error}</Banner>}

                <div className={styles.modalActions}>
                    <Button variant="secondary" onClick={() => setShowPaidModal(false)} disabled={markPaid.isPending}>Отмена</Button>
                    <Button onClick={submitPaid} isLoading={markPaid.isPending}>
                        Подтвердить оплату {formatPrice(payment.amount)}
                    </Button>
                </div>
            </Modal>

            {/* Модалка «Не получили» */}
            <Modal isOpen={showDisputeModal} onClose={() => setShowDisputeModal(false)} title="Оплата не получена">
                <p className="text-secondary">
                    Опишите ситуацию. Будет открыт спор по оплате, автоматическое подтверждение остановится.
                </p>
                <Textarea
                    label="Что произошло"
                    rows={4}
                    maxLength={2000}
                    placeholder="Например: перевод на Kaspi не поступил"
                    value={reason}
                    onChange={(e) => setReason(e.target.value)}
                    required
                />
                {error && <Banner tone="danger">{error}</Banner>}
                <div className={styles.modalActions}>
                    <Button variant="secondary" onClick={() => setShowDisputeModal(false)} disabled={dispute.isPending}>Отмена</Button>
                    <Button variant="danger" onClick={submitDispute} isLoading={dispute.isPending}>Открыть спор</Button>
                </div>
            </Modal>
        </Card>
    );
}

export default PaymentBlock;
