'use client';

import React, { useRef, useState } from 'react';
import { Check } from 'lucide-react';
import { motion, useMotionValueEvent, useScroll } from 'framer-motion';
import { t } from './landing.texts';
import { useReducedMotion } from './useBuildProgress';
import styles from './landing.module.css';

const STEPS = t.how.steps.length;

export function HowItWorks() {
    const reduced = useReducedMotion();
    const listRef = useRef<HTMLDivElement>(null);
    const [active, setActive] = useState(0);
    const { scrollYProgress } = useScroll({ target: listRef, offset: ['start 80%', 'end 40%'] });

    // setState только при смене активного шага
    useMotionValueEvent(scrollYProgress, 'change', (p) => {
        const next = Math.min(STEPS - 1, Math.max(0, Math.floor(p * STEPS)));
        setActive((prev) => (prev === next ? prev : next));
    });

    // reduced-motion: активного шага нет, все шаги в обычном виде
    const current = reduced ? -1 : active;

    return (
        <section id="how" className={`${styles.section} ${styles.anchor}`}>
            <div className={styles.wrap}>
                <div className={styles.sectionHead}>
                    <h2 className={styles.h2}>{t.how.title}</h2>
                    <p className={styles.lead}>{t.how.lead}</p>
                </div>
                <div ref={listRef} className={styles.how}>
                    {!reduced && (
                        <>
                            <div className={styles.howTrackH} aria-hidden>
                                <motion.div className={styles.howFillH} style={{ scaleX: scrollYProgress }} />
                            </div>
                            <div className={styles.howTrackV} aria-hidden>
                                <motion.div className={styles.howFillV} style={{ scaleY: scrollYProgress }} />
                            </div>
                        </>
                    )}
                    <ol className={styles.howList}>
                        {t.how.steps.map((s, i) => {
                            const state = i < current ? 'Done' : i === current ? 'Active' : '';
                            return (
                                <li
                                    key={s.title}
                                    className={`${styles.card} ${styles.howItem} ${state ? styles[`howItem${state}`] : ''}`}
                                    aria-current={state === 'Active' ? 'step' : undefined}
                                >
                                    <span
                                        className={`${styles.stepNum} ${state ? styles[`stepNum${state}`] : i === STEPS - 1 ? styles.stepNumLast : ''}`}
                                    >
                                        {state === 'Done' ? <Check size={16} aria-label="Пройдено" /> : i + 1}
                                    </span>
                                    <h3 className={styles.cardTitle}>{s.title}</h3>
                                    <p className={styles.cardText}>{s.text}</p>
                                </li>
                            );
                        })}
                    </ol>
                </div>
            </div>
        </section>
    );
}
