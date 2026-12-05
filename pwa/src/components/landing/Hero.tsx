'use client';

import React, { useEffect, useRef, useState } from 'react';
import dynamic from 'next/dynamic';
import Link from 'next/link';
import { useMotionValueEvent, type MotionValue } from 'framer-motion';
import { ArrowRight, BadgeCheck, CheckCircle2 } from 'lucide-react';
import { Button } from '@/components/Button';
import { Badge } from '@/components/ui';
import { HousePoster } from './HousePoster';
import { StagePanel, type StageState } from './StagePanel';
import { useBuildProgress, useIsDesktop, useReducedMotion, useWeakDevice, type BuildMode } from './useBuildProgress';
import { t } from './landing.texts';
import styles from './landing.module.css';

const CHECK_ICONS = [CheckCircle2, BadgeCheck];

/** Заглушка того же размера, что и сцена: постер готового дома, никакого layout shift */
function ScenePlaceholder() {
    return <div className={styles.sceneSkeleton}><HousePoster eager /></div>;
}

// three.js попадает в отдельный чанк и грузится только при рендере этого компонента
const HouseScene = dynamic(() => import('./HouseScene'), { ssr: false, loading: () => <ScenePlaceholder /> });

/** Статичный кадр готового дома для слабых устройств / без WebGL / reduced-motion */
function HouseFallback() {
    return (
        <div className={styles.sceneSkeleton} role="img" aria-label={t.hero.sceneLabel}>
            <HousePoster eager />
        </div>
    );
}

const STEP = 0.2;

function snapshot(p: number): { key: string; percent: number } {
    let key = '';
    for (let i = 0; i < 5; i++) {
        // p / STEP - i, а не (p - i * STEP) / STEP: иначе при p = 1 у этапа 5 выходит 0.999… и он не «Принят»
        const local = Math.min(1, Math.max(0, p / STEP - i));
        key += local <= 0 ? 'p' : local >= 1 ? 'a' : 'r';
    }
    return { key, percent: Math.round(Math.min(1, Math.max(0, p)) * 100) };
}

const STATE_BY_CHAR: Record<string, StageState> = { p: 'pending', r: 'review', a: 'accepted' };

/** Панель этапов, синхронная со сценой: state меняется только при смене статуса или шага 1% */
function LiveStagePanel({ progress }: { progress: MotionValue<number> }) {
    const [snap, setSnap] = useState(() => snapshot(progress.get()));
    useMotionValueEvent(progress, 'change', (v) => {
        const next = snapshot(v);
        setSnap((prev) => (prev.key === next.key && prev.percent === next.percent ? prev : next));
    });
    const states = snap.key.split('').map((c) => STATE_BY_CHAR[c]);
    return <StagePanel states={states} percent={snap.percent} />;
}

export function Hero() {
    const heroRef = useRef<HTMLElement>(null);
    const sceneRef = useRef<HTMLDivElement>(null);
    const reduced = useReducedMotion();
    const weak = useWeakDevice();
    const desktop = useIsDesktop();
    const [loadScene, setLoadScene] = useState(false);

    const flat = reduced || weak; // без pin и анимации: сразу готовый дом
    const mode: BuildMode = flat ? 'done' : desktop ? 'scroll' : 'auto';
    const progress = useBuildProgress(heroRef, sceneRef, mode);

    // Сцена подгружается после первой отрисовки, чтобы LCP оставался текстом заголовка.
    // На телефоне three.js (≈190 KB gzip) грузится только после первого действия пользователя:
    // до этого виден постер готового дома, а главный поток свободен (TBT, ТЗ-11 п. 8).
    useEffect(() => {
        if (flat) return;
        if (!desktop) {
            const events = ['scroll', 'wheel', 'touchstart', 'pointerdown', 'keydown'] as const;
            const start = () => setLoadScene(true);
            events.forEach((e) => window.addEventListener(e, start, { once: true, passive: true }));
            return () => events.forEach((e) => window.removeEventListener(e, start));
        }
        let cancel: () => void;
        const w = window as Window & Partial<Pick<Window, 'requestIdleCallback' | 'cancelIdleCallback'>>;
        if (w.requestIdleCallback && w.cancelIdleCallback) {
            const id = w.requestIdleCallback(() => setLoadScene(true), { timeout: 1500 });
            const cancelIdle = w.cancelIdleCallback;
            cancel = () => cancelIdle(id);
        } else {
            const id = window.setTimeout(() => setLoadScene(true), 300);
            cancel = () => window.clearTimeout(id);
        }
        return cancel;
    }, [flat, desktop]);

    return (
        <section ref={heroRef} className={`${styles.hero} ${flat ? '' : styles.heroPinned}`}>
            <div className={styles.heroSticky}>
                <div className={styles.heroInner}>
                    <div className={styles.heroText}>
                        <Badge tone="primary" className={styles.heroBadge}>{t.hero.badge}</Badge>
                        <h1 className={styles.heroTitle}>{t.hero.title}</h1>
                        <p className={styles.heroLead}>{t.hero.lead}</p>
                        <div className={styles.heroActions}>
                            <Button href="/register?role=CUSTOMER" variant="accent" size="lg">
                                {t.hero.ctaStart} <ArrowRight size={18} />
                            </Button>
                            <Button href="#product" variant="secondary" size="lg">{t.hero.ctaDemo}</Button>
                        </div>
                        <Link href="/register?role=BRIGADE" className={styles.heroBrigade}>{t.hero.ctaBrigade} →</Link>
                        <div className={styles.heroChecks}>
                            {t.hero.checks.map((text, i) => {
                                const Icon = CHECK_ICONS[i] ?? CheckCircle2;
                                return <span key={text}><Icon size={18} /> {text}</span>;
                            })}
                        </div>
                    </div>
                    <div className={styles.heroStage}>
                        <div ref={sceneRef} className={styles.scene} aria-hidden={flat ? undefined : true}>
                            {flat ? (
                                <HouseFallback />
                            ) : loadScene ? (
                                <HouseScene progress={progress} interactive={mode === 'scroll'} />
                            ) : (
                                <ScenePlaceholder />
                            )}
                        </div>
                        <LiveStagePanel progress={progress} />
                    </div>
                </div>
            </div>
        </section>
    );
}
