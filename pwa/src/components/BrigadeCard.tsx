'use client';

import React from 'react';
import Link from 'next/link';
import { BadgeCheck, Star } from 'lucide-react';
import { Avatar } from '@/components/Avatar';
import { Badge } from '@/components/ui';
import { SPECIALIZATION_LABELS, type BrigadeProfile } from '@/types/brigade.types';
import styles from './BrigadeCard.module.css';

function pluralYears(n: number): string {
    const m10 = n % 10;
    const m100 = n % 100;
    if (m10 === 1 && m100 !== 11) return 'год';
    if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return 'года';
    return 'лет';
}

/** Карточка бригады: каталог и блок «Проверенные бригады» на лендинге */
export function BrigadeCard({ brigade, action }: { brigade: BrigadeProfile; action?: React.ReactNode }) {
    const name = brigade.user?.fullName || 'Бригада';
    const meta = [
        brigade.user?.city,
        brigade.experienceYears ? `${brigade.experienceYears} ${pluralYears(brigade.experienceYears)} опыта` : null,
    ].filter(Boolean).join(' · ');

    return (
        <article className={styles.card}>
            <Link href={`/brigades/${brigade.id}`} className={styles.head}>
                <Avatar name={name} src={brigade.user?.avatarUrl} size="md" />
                <div className={styles.headText}>
                    <h3 className={styles.name}>
                        {name}
                        {brigade.isVerified && <BadgeCheck size={16} className={styles.verified} aria-label="Верифицирована" />}
                    </h3>
                    {meta && <p className={styles.meta}>{meta}</p>}
                </div>
            </Link>
            <div className={styles.rating}>
                <Star size={16} className={styles.star} />
                <span className={styles.ratingValue}>{brigade.rating ? brigade.rating.toFixed(1).replace('.', ',') : '—'}</span>
                <span className={styles.ratingMeta}>· {brigade.totalOrders ?? 0} заказов</span>
            </div>
            {brigade.specializations?.length > 0 && (
                <div className={styles.tags}>
                    {brigade.specializations.slice(0, 4).map((s) => (
                        <Badge key={s} size="sm">{SPECIALIZATION_LABELS[s] ?? s}</Badge>
                    ))}
                </div>
            )}
            {brigade.description && <p className={styles.description}>{brigade.description}</p>}
            {action && <div className={styles.actions}>{action}</div>}
        </article>
    );
}
