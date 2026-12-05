import React from 'react';
import { ShieldCheck } from 'lucide-react';
import { Button } from '@/components/Button';
import { t } from './landing.texts';
import { Reveal } from './Reveal';
import styles from './landing.module.css';

export function FinalCta() {
    return (
        <section className={styles.section}>
            <div className={styles.wrap}>
                <Reveal className={styles.cta}>
                    <ShieldCheck size={32} className={styles.ctaIcon} />
                    <div className={styles.ctaText}>
                        <h2 className={styles.h2}>{t.finalCta.title}</h2>
                        <p className={styles.lead}>{t.finalCta.lead}</p>
                    </div>
                    <div className={styles.ctaActions}>
                        <Button href="/register?role=CUSTOMER" variant="accent" size="lg">{t.finalCta.start}</Button>
                        <Button href="/login" variant="secondary" size="lg">{t.finalCta.login}</Button>
                    </div>
                </Reveal>
            </div>
        </section>
    );
}
