'use client';

import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { Lock } from 'lucide-react';
import { milestonesApi } from '@/api/milestones.api';
import { Card } from '@/components/ui';
import { formatDateTime } from '@/utils/format';
import type { MilestoneEventType } from '@/types/order.types';
import styles from './MilestoneJournal.module.css';

const LABELS: Record<MilestoneEventType, string> = {
    MEDIA_UPLOADED: 'Загружено фото',
    SUBMITTED: 'Этап сдан на проверку',
    REVIEWED: 'Заказчик проверил критерии',
    CONFIRMED: 'Этап принят',
    AUTO_CONFIRMED: 'Этап принят автоматически (48 ч)',
    REWORK_REQUESTED: 'Отправлен на доработку',
    REWORK_OVERDUE: 'Срок доработки истёк',
    DISPUTE_OPENED: 'Открыт спор',
    DISPUTE_RESOLVED: 'Спор решён',
    PAYMENT_DUE: 'Этап стал к оплате',
    PAYMENT_MARKED_PAID: 'Заказчик отметил оплату',
    PAYMENT_CONFIRMED: 'Оплата подтверждена',
    PAYMENT_DISPUTED: 'Спор по оплате',
    PAYMENT_AMOUNT_CHANGED: 'Сумма оплаты изменена',
};

const TONE: Partial<Record<MilestoneEventType, string>> = {
    CONFIRMED: styles.success,
    AUTO_CONFIRMED: styles.success,
    PAYMENT_CONFIRMED: styles.success,
    REWORK_REQUESTED: styles.warning,
    REWORK_OVERDUE: styles.danger,
    DISPUTE_OPENED: styles.danger,
    PAYMENT_DISPUTED: styles.danger,
};

/** Журнал этапа: неизменяемая история переходов этапа, оплаты и спора (новые сверху) */
export function MilestoneJournal({ orderId, milestoneId }: { orderId: string; milestoneId: string }) {
    const { data: events, isLoading } = useQuery({
        queryKey: ['milestones', 'events', orderId, milestoneId],
        queryFn: () => milestonesApi.getEvents(orderId, milestoneId),
    });
    const list = [...(events ?? [])].sort((a, b) => +new Date(b.createdAt) - +new Date(a.createdAt));

    return (
        <Card
            title="Журнал этапа"
            actions={<span className={styles.locked}><Lock size={14} /> Неизменяемый</span>}
        >
            {isLoading && <p className={styles.muted}>Загрузка…</p>}
            {!isLoading && list.length === 0 && <p className={styles.muted}>Записей пока нет.</p>}
            {list.length > 0 && (
                <ol className={styles.timeline}>
                    {list.map((e) => (
                        <li key={e.id} className={TONE[e.type]}>
                            <span className={styles.event}>{LABELS[e.type] ?? e.type}</span>
                            {(e.payload?.justification || e.payload?.reasons || e.type === 'PAYMENT_AMOUNT_CHANGED') && (
                                <span className={styles.details}>
                                    {e.payload?.justification}
                                    {e.payload?.reasons}
                                    {e.type === 'PAYMENT_AMOUNT_CHANGED' && e.payload && `${e.payload.from} → ${e.payload.to} ₸`}
                                </span>
                            )}
                            <span className={styles.time}>{formatDateTime(e.createdAt)}</span>
                        </li>
                    ))}
                </ol>
            )}
            <p className={styles.muted}>Записи журнала нельзя изменить задним числом — они попадают в пакет документов.</p>
        </Card>
    );
}

export default MilestoneJournal;
