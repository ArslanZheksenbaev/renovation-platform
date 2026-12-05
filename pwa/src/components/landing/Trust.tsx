import React from 'react';
import { CheckCircle2, Clock, FileSignature, Lock, Scale } from 'lucide-react';
import { t } from './landing.texts';
import { Reveal } from './Reveal';
import styles from './landing.module.css';

const ICONS = [CheckCircle2, Clock, Lock, FileSignature, Scale];

export function Trust() {
    return (
        <section className={styles.section}>
            <div className={styles.wrap}>
                <div className={styles.sectionHead}>
                    <h2 className={styles.h2}>{t.trust.title}</h2>
                    <p className={styles.lead}>{t.trust.lead}</p>
                </div>
                <div className={`${styles.grid} ${styles.grid5}`}>
                    {t.trust.items.map((item, i) => {
                        const Icon = ICONS[i] ?? CheckCircle2;
                        return (
                            <Reveal as="article" key={item.title} index={i} className={styles.card}>
                                <span className={styles.trustIcon}><Icon size={20} /></span>
                                <h3 className={styles.cardTitle}>{item.title}</h3>
                                <p className={styles.cardText}>{item.text}</p>
                            </Reveal>
                        );
                    })}
                </div>
            </div>
        </section>
    );
}
