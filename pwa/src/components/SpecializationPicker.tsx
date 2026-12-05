'use client';

import React from 'react';
import { SPECIALIZATION_LABELS, type Specialization } from '@/types/brigade.types';
import { cx } from '@/components/ui';
import styles from './SpecializationPicker.module.css';

/** Мультивыбор специализаций чипами; max ограничивает число выбранных */
export function SpecializationPicker({
    value,
    onChange,
    max,
}: {
    value: Specialization[];
    onChange: (v: Specialization[]) => void;
    max?: number;
}) {
    const toggle = (s: Specialization) =>
        onChange(value.includes(s) ? value.filter((x) => x !== s) : [...value, s]);
    const full = max !== undefined && value.length >= max;

    return (
        <div className={styles.chips}>
            {(Object.keys(SPECIALIZATION_LABELS) as Specialization[]).map((s) => {
                const on = value.includes(s);
                return (
                    <button
                        key={s}
                        type="button"
                        className={cx(styles.chip, on && styles.chipOn)}
                        onClick={() => toggle(s)}
                        aria-pressed={on}
                        disabled={!on && full}
                    >
                        {SPECIALIZATION_LABELS[s]}
                    </button>
                );
            })}
        </div>
    );
}
