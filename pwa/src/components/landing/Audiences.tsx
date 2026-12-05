import React from 'react';
import { Check } from 'lucide-react';
import { Button } from '@/components/Button';
import { t } from './landing.texts';
import { Reveal } from './Reveal';
import styles from './landing.module.css';

export function Audiences() {
    const { customers, brigades } = t.audiences;
    return (
        <section className={styles.section}>
            <div className={`${styles.wrap} ${styles.grid} ${styles.grid2}`}>
                <Reveal as="article" className={`${styles.card} ${styles.audience}`}>
                    <h3 className={styles.h3}>{customers.title}</h3>
                    <ul className={styles.checkList}>
                        {customers.items.map((item) => <li key={item}><Check size={18} /> <span>{item}</span></li>)}
                    </ul>
                </Reveal>
                <Reveal as="article" index={1} className={`${styles.card} ${styles.audience}`}>
                    <h3 className={styles.h3}>{brigades.title}</h3>
                    <ul className={styles.checkList}>
                        {brigades.items.map((item) => <li key={item}><Check size={18} /> <span>{item}</span></li>)}
                    </ul>
                    <div className={styles.audienceAction}>
                        <Button href="/register?role=BRIGADE" variant="secondary">{brigades.cta}</Button>
                    </div>
                </Reveal>
            </div>
        </section>
    );
}
