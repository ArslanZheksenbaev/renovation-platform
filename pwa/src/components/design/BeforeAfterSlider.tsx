'use client';

import React, { useCallback, useRef, useState } from 'react';
import { ChevronsLeftRight } from 'lucide-react';
import styles from './design.module.css';

/** Слайдер «до/после»: тянется мышью, пальцем и стрелками клавиатуры */
export function BeforeAfterSlider({ beforeUrl, afterUrl }: { beforeUrl: string; afterUrl: string }) {
    const ref = useRef<HTMLDivElement>(null);
    const [pos, setPos] = useState(50);
    const dragging = useRef(false);

    const move = useCallback((clientX: number) => {
        const el = ref.current;
        if (!el) return;
        const r = el.getBoundingClientRect();
        if (r.width === 0) return;
        setPos(Math.max(0, Math.min(100, ((clientX - r.left) / r.width) * 100)));
    }, []);

    return (
        <div
            ref={ref}
            className={styles.ba}
            role="slider"
            tabIndex={0}
            aria-label="Сравнение до и после"
            aria-valuemin={0}
            aria-valuemax={100}
            aria-valuenow={Math.round(pos)}
            onPointerDown={(e) => {
                dragging.current = true;
                e.currentTarget.setPointerCapture(e.pointerId);
                move(e.clientX);
            }}
            onPointerMove={(e) => dragging.current && move(e.clientX)}
            onPointerUp={() => (dragging.current = false)}
            onPointerCancel={() => (dragging.current = false)}
            onKeyDown={(e) => {
                if (e.key === 'ArrowLeft') setPos((p) => Math.max(0, p - 5));
                if (e.key === 'ArrowRight') setPos((p) => Math.min(100, p + 5));
            }}
        >
            {/* eslint-disable-next-line @next/next/no-img-element */}
            <img className={styles.baImg} src={afterUrl} alt="Комната после" draggable={false} />
            <div style={{ position: 'absolute', inset: 0, clipPath: `inset(0 ${100 - pos}% 0 0)` }}>
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img className={styles.baBefore} src={beforeUrl} alt="Комната до" draggable={false} />
            </div>
            <span className={styles.baTag} style={{ left: 8 }}>До</span>
            <span className={styles.baTag} style={{ right: 8 }}>После</span>
            <div className={styles.baHandle} style={{ left: `${pos}%` }}>
                <span className={styles.baKnob}><ChevronsLeftRight size={18} /></span>
            </div>
        </div>
    );
}
