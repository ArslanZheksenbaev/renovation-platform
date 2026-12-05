'use client';

import React, { useRef } from 'react';
import Image from 'next/image';
import { motion, useScroll, useTransform } from 'framer-motion';
import { useIsDesktop, useReducedMotion } from './useBuildProgress';
import { t } from './landing.texts';
import styles from './landing.module.css';

export function ProductShots() {
    const ref = useRef<HTMLElement>(null);
    const reduced = useReducedMotion();
    const desktop = useIsDesktop();
    const { scrollYProgress } = useScroll({ target: ref, offset: ['start end', 'center center'] });
    const rotateX = useTransform(scrollYProgress, [0, 1], [8, 0]);
    const rotateY = useTransform(scrollYProgress, [0, 1], [-6, 0]);
    const tilt = !reduced && desktop;

    return (
        <section ref={ref} id="product" className={`${styles.section} ${styles.anchor}`}>
            <div className={styles.wrap}>
                <div className={styles.sectionHead}>
                    <h2 className={styles.h2}>{t.product.title}</h2>
                    <p className={styles.lead}>{t.product.lead}</p>
                </div>
                <div className={styles.shotsStage}>
                    <motion.div className={styles.shotsTilt} style={tilt ? { rotateX, rotateY } : undefined}>
                        <figure className={`${styles.shotFigure} ${styles.shotMain}`}>
                            <div className={`${styles.frame} ${styles.frameDesktop}`}>
                                <div className={styles.frameBar}>
                                    <i /><i /><i />
                                    <span className={styles.frameAddress}>{t.product.address}</span>
                                </div>
                                <div className={styles.frameImg} style={{ aspectRatio: '2480 / 1800' }}>
                                    <Image
                                        src="/landing/shots/stage-desktop.jpg"
                                        alt={t.product.stageAlt}
                                        width={2480}
                                        height={1800}
                                        sizes="(min-width: 1024px) 70vw, 100vw"
                                        loading="lazy"
                                    />
                                </div>
                            </div>
                            <figcaption className={styles.caption}>{t.product.stageCaption}</figcaption>
                        </figure>
                        <figure className={`${styles.shotFigure} ${styles.shotPhone}`}>
                            <div className={`${styles.frame} ${styles.frameMobile}`}>
                                <div className={styles.frameImg} style={{ aspectRatio: '1170 / 2532' }}>
                                    <Image
                                        src="/landing/shots/stage-mobile.jpg"
                                        alt={t.product.mobileAlt}
                                        width={1170}
                                        height={2532}
                                        sizes="(min-width: 1024px) 22vw, 240px"
                                        loading="lazy"
                                    />
                                </div>
                            </div>
                            <figcaption className={styles.caption}>{t.product.mobileCaption}</figcaption>
                        </figure>
                        <figure className={`${styles.shotFigure} ${styles.shotList}`}>
                            <div className={`${styles.frame} ${styles.frameCard}`}>
                                <div className={styles.frameImg} style={{ aspectRatio: '2496 / 546' }}>
                                    <Image
                                        src="/landing/shots/order-stages-desktop.jpg"
                                        alt={t.product.listAlt}
                                        width={2496}
                                        height={546}
                                        sizes="(min-width: 1024px) 65vw, 100vw"
                                        loading="lazy"
                                    />
                                </div>
                            </div>
                            <figcaption className={styles.caption}>{t.product.listCaption}</figcaption>
                        </figure>
                    </motion.div>
                </div>
            </div>
        </section>
    );
}
