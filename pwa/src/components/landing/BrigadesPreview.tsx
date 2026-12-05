'use client';

import React from 'react';
import { Users } from 'lucide-react';
import { BrigadeCard } from '@/components/BrigadeCard';
import { Button } from '@/components/Button';
import { Skeleton } from '@/components/Skeleton';
import { Empty } from '@/components/ui';
import { useBrigades } from '@/hooks/useBrigades';
import { t } from './landing.texts';
import { Reveal } from './Reveal';
import styles from './landing.module.css';

const COUNT = 4;
/** Минимальная высота карточки бригады (шапка, рейтинг, теги, описание) — чтобы скелетон не давал сдвига */
const BRIGADE_CARD_MIN_HEIGHT = 240;

export function BrigadesPreview() {
    const { data, isLoading, isError } = useBrigades({ verified: true, size: COUNT });
    const items = (data?.items ?? []).slice(0, COUNT);

    return (
        <section className={styles.section}>
            <div className={styles.wrap}>
                <div className={styles.sectionHeadRow}>
                    <div className={styles.sectionHead}>
                        <h2 className={styles.h2}>{t.brigades.title}</h2>
                        <p className={styles.lead}>{t.brigades.lead}</p>
                    </div>
                    <Button href="/brigades" variant="secondary">{t.brigades.all}</Button>
                </div>
                {isLoading ? (
                    <div className={`${styles.grid} ${styles.grid4}`} aria-hidden>
                        {Array.from({ length: COUNT }, (_, i) => (
                            <Skeleton key={i} height={BRIGADE_CARD_MIN_HEIGHT} borderRadius="var(--radius-md)" />
                        ))}
                    </div>
                ) : isError ? (
                    <Empty icon={<Users size={24} />} title={t.brigades.errorTitle} text={t.brigades.errorText} action={<Button href="/brigades" variant="secondary">{t.brigades.all}</Button>} />
) : items.length === 0 ? (
                    <Empty icon={<Users size={24} />} title={t.brigades.emptyTitle} text={t.brigades.emptyText} />
                ) : (
                    <div className={`${styles.grid} ${styles.grid4}`}>
                        {items.map((b, i) => (
                            <Reveal key={b.id} index={i} className={styles.brigadeCell}><BrigadeCard brigade={b} /></Reveal>
                        ))}
                    </div>
                )}
            </div>
        </section>
    );
}

