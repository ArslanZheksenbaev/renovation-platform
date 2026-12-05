'use client';

import React from 'react';
import { useDesignQuota } from '@/hooks/useDesign';
import { cx } from '@/components/ui';
import { formatDateShort } from '@/utils/format';
import styles from './design.module.css';

const MONTHS_PREP = ['январе', 'феврале', 'марте', 'апреле', 'мае', 'июне', 'июле', 'августе', 'сентябре', 'октябре', 'ноябре', 'декабре'];

/** Месяц квоты в Asia/Almaty: periodEndsAt — начало следующего месяца, берём момент на мс раньше */
function quotaMonth(periodEndsAt: string): string | null {
    const t = Date.parse(periodEndsAt);
    if (Number.isNaN(t)) return null;
    const m = Number(new Intl.DateTimeFormat('en-US', { month: 'numeric', timeZone: 'Asia/Almaty' }).format(new Date(t - 1)));
    return MONTHS_PREP[m - 1] ?? null;
}

export function QuotaBadge({ onPlans }: { onPlans: () => void }) {
    const { data: q, isLoading } = useDesignQuota();
    if (isLoading || !q) return <div className={styles.quota} aria-busy="true">Загружаем лимит…</div>;

    let text: string;
    if (q.plan === 'PRO') {
        const until = q.subscriptionEndsAt ?? q.periodEndsAt;
        text = `PRO${until ? ` до ${formatDateShort(until)}` : ''} · осталось ${q.remaining} из ${q.limit}`;
    } else {
        // periodEndsAt — начало следующего месяца, месяц квоты — предыдущий
        const month = q.periodEndsAt ? quotaMonth(q.periodEndsAt) : null;
        text = `Осталось ${q.remaining} из ${q.limit}${month ? ` в ${month}` : ' в этом месяце'}`;
    }
    return (
        <div className={cx(styles.quota, q.plan === 'PRO' && styles.quotaPro, q.remaining === 0 && styles.quotaEmpty)}>
            <span>{text}</span>
            <button type="button" className={styles.linkBtn} onClick={onPlans}>Тарифы</button>
        </div>
    );
}
