import React from 'react';
import { t } from './landing.texts';
import { Reveal } from './Reveal';
import styles from './landing.module.css';

export function Pains() {
    return (
        <section className={styles.section}>
            <div className={styles.wrap}>
                <div className={styles.sectionHead}>
                    <h2 className={styles.h2}>{t.pains.title}</h2>
                    <p className={styles.lead}>{t.pains.lead}</p>
                </div>
                <div className={`${styles.grid} ${styles.grid3}`}>
                    {t.pains.items.map((p, i) => (
                        <Reveal as="article" key={p.title} index={i} className={styles.card}>
                            <h3 className={styles.cardTitle}>{p.title}</h3>
                            <p className={styles.cardText}>{p.text}</p>
                        </Reveal>
                    ))}
                </div>
            </div>
        </section>
    );
}
