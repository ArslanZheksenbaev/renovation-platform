import React from 'react';
import Image from 'next/image';
import { ArrowRight, Check } from 'lucide-react';
import { Button } from '@/components/Button';
import { t } from './landing.texts';
import styles from './landing.module.css';

export function DesignEstimate() {
    return (
        <section id="design" className={`${styles.section} ${styles.anchor}`}>
            <div className={`${styles.wrap} ${styles.designGrid}`}>
                <div className={styles.designText}>
                    <h2 className={styles.h2}>{t.design.title}</h2>
                    <p className={styles.lead}>{t.design.lead}</p>
                    <ul className={styles.checkList}>
                        {t.design.points.map((p) => (
                            <li key={p}><Check size={18} /> <span>{p}</span></li>
                        ))}
                    </ul>
                    <p className={styles.disclaimer}>{t.design.disclaimer}</p>
                    <div>
                        <Button href="/register?role=CUSTOMER" variant="accent" size="lg">
                            {t.design.cta} <ArrowRight size={18} />
                        </Button>
                    </div>
                </div>
                <div className={styles.designShots}>
                    <figure className={styles.shotFigure}>
                        <div className={`${styles.frame} ${styles.frameDesktop}`}>
                            <div className={styles.frameBar}>
                                <i /><i /><i />
                                <span className={styles.frameAddress}>{t.design.address}</span>
                            </div>
                            <div className={styles.frameImg} style={{ aspectRatio: '2480 / 1680' }}>
                                <Image
                                    src="/landing/shots/estimate-desktop.jpg"
                                    alt={t.design.estimateAlt}
                                    width={2480}
                                    height={1680}
                                    sizes="(min-width: 1024px) 55vw, 100vw"
                                    loading="lazy"
                                />
                            </div>
                        </div>
                        <figcaption className={styles.caption}>{t.design.estimate}</figcaption>
                    </figure>
                </div>
            </div>
        </section>
    );
}
