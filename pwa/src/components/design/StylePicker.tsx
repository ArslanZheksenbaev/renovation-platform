'use client';

import React, { useState } from 'react';
import { Check } from 'lucide-react';
import { cx } from '@/components/ui';
import type { DesignStyle } from '@/types/design.types';
import styles from './design.module.css';

function StyleCard({ style, active, onSelect }: { style: DesignStyle; active: boolean; onSelect: () => void }) {
    const [broken, setBroken] = useState(false);
    const src = style.previewImage || `/design-styles/${style.code}.jpg`;
    const mats = style.materials.slice(0, 4).map((m) => m.name).join(' · ');
    return (
        <button type="button" className={cx(styles.styleCard, active && styles.styleCardActive)} aria-pressed={active} onClick={onSelect}>
            <span className={styles.stylePreview}>
                {broken ? (
                    <span className={styles.placeholder}>{style.name}</span>
                    ) : (
                    // eslint-disable-next-line @next/next/no-img-element
                    <img src={src} alt={style.name} loading="lazy" onError={() => setBroken(true)} />
                )}
                {active && <span className={styles.styleCheck}><Check size={16} /></span>}
            </span>
            <span className={styles.styleBody}>
                <span className={styles.styleName}>{style.name}</span>
                {mats && <span className={styles.styleMats}>{mats}</span>}
            </span>
        </button>
    );
}

export function StylePicker({ styles: items, value, onChange }: { styles: DesignStyle[]; value: string | null; onChange: (code: string) => void }) {
    return (
        <div className={styles.styleGrid} role="group" aria-label="Стиль интерьера">
            {items.map((s) => (
                <StyleCard key={s.code} style={s} active={value === s.code} onSelect={() => onChange(s.code)} />
            ))}
        </div>
    );
}
