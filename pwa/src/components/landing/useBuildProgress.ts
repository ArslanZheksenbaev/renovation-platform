'use client';

import { useEffect, useSyncExternalStore, type RefObject } from 'react';
import { animate, useMotionValue, useScroll, type MotionValue } from 'framer-motion';

/** scroll — desktop, прогресс ведёт скролл; auto — mobile, 6 с при появлении; done — сразу 1 */
export type BuildMode = 'scroll' | 'auto' | 'done';

function subscribeMedia(query: string) {
    return (cb: () => void) => {
        const mq = window.matchMedia(query);
        mq.addEventListener('change', cb);
        return () => mq.removeEventListener('change', cb);
    };
}

const subscribeReduced = subscribeMedia('(prefers-reduced-motion: reduce)');
const subscribeDesktop = subscribeMedia('(min-width: 1024px)');

export function useReducedMotion(): boolean {
    return useSyncExternalStore(
        subscribeReduced,
        () => window.matchMedia('(prefers-reduced-motion: reduce)').matches,
        () => false,
    );
}

export function useIsDesktop(): boolean {
    return useSyncExternalStore(
        subscribeDesktop,
        () => window.matchMedia('(min-width: 1024px)').matches,
        () => true,
    );
}

let weakCache: boolean | undefined;

/** Слабое устройство или нет WebGL: 3D не грузим вообще */
function detectWeak(): boolean {
    if (weakCache !== undefined) return weakCache;
    const nav = navigator as Navigator & { deviceMemory?: number };
    let weak = nav.hardwareConcurrency <= 4 || (nav.deviceMemory ?? 8) <= 4;
    if (!weak) {
        try {
            const canvas = document.createElement('canvas');
            const gl = canvas.getContext('webgl2') ?? canvas.getContext('webgl');
            weak = !gl;
            gl?.getExtension('WEBGL_lose_context')?.loseContext();
        } catch {
            weak = true;
        }
    }
    weakCache = weak;
    return weak;
}

export function useWeakDevice(): boolean {
    return useSyncExternalStore(
        () => () => {},
        detectWeak,
        () => false,
    );
}

/**
 * Прогресс стройки 0…1 как MotionValue (без ререндеров React на каждый кадр).
 * scroll: sticky-секция hero ~400vh, прогресс = scrollYProgress секции (Lenis скроллит window — события обычные).
 */
const SCROLL_BUILD_END = 0.9;

export function useBuildProgress(
    heroRef: RefObject<HTMLElement | null>,
    sceneRef: RefObject<HTMLElement | null>,
    mode: BuildMode,
): MotionValue<number> {
    const progress = useMotionValue(mode === 'done' ? 1 : 0);
    const { scrollYProgress } = useScroll({ target: heroRef, offset: ['start start', 'end end'] });

    useEffect(() => {
        if (mode === 'done') {
            progress.set(1);
            return;
        }
        if (mode === 'scroll') {
            // стройка заканчивается на 90% скролла секции: последние 10% — готовый дом, все этапы «Принят»
            // (scrollYProgress на краю секции не всегда доходит ровно до 1)
            const toBuild = (v: number) => Math.min(1, v / SCROLL_BUILD_END);
            progress.set(toBuild(scrollYProgress.get()));
            return scrollYProgress.on('change', (v) => progress.set(toBuild(v)));
        }
        progress.set(0);
        const el = sceneRef.current;
        if (!el) return;
        let controls: ReturnType<typeof animate> | undefined;
        const io = new IntersectionObserver(
            (entries) => {
                if (!entries.some((e) => e.isIntersecting)) return;
                io.disconnect();
                controls = animate(progress, 1, { duration: 6, ease: 'easeInOut' });
            },
            { threshold: 0.4 },
        );
        io.observe(el);
        return () => {
            io.disconnect();
            controls?.stop();
        };
    }, [mode, progress, scrollYProgress, sceneRef]);

    return progress;
}
