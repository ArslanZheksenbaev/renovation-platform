'use client';

import React from 'react';
import { Input } from '@/components/ui';
import { DESIGN_LIMITS } from '@/types/design.types';
import styles from './design.module.css';

export interface DimensionsValue {
    length: string;
    width: string;
    height: string;
}

export const parseMeters = (v: string) => Number(v.replace(',', '.'));

export function validateDimensions(v: DimensionsValue): Partial<Record<keyof DimensionsValue, string>> {
    const check = (raw: string, min: number, max: number) => {
        const n = parseMeters(raw);
        if (!raw.trim() || Number.isNaN(n)) return 'Укажите размер';
        if (n < min || n > max) return `От ${min} до ${max} м`;
        if (!/^\d+(?:[.,]\d{1,2})?$/.test(raw.trim())) return 'Не больше двух знаков после запятой';
        return undefined;
    };
    const L = DESIGN_LIMITS;
    return {
        length: check(v.length, L.length.min, L.length.max),
        width: check(v.width, L.width.min, L.width.max),
        height: check(v.height, L.height.min, L.height.max),
    };
}

export function DimensionsFields({
    value,
    onChange,
    errors,
}: {
    value: DimensionsValue;
    onChange: (v: DimensionsValue) => void;
    errors?: Partial<Record<keyof DimensionsValue, string>>;
}) {
    const l = parseMeters(value.length);
    const w = parseMeters(value.width);
    const area = l > 0 && w > 0 && !Number.isNaN(l) && !Number.isNaN(w) ? l * w : null;
    const field = (key: keyof DimensionsValue, label: string) => (
        <Input
            label={label}
            type="number"
            inputMode="decimal"
            step="0.01"
            placeholder="0.00"
            addon="м"
            value={value[key]}
            error={errors?.[key]}
            onChange={(e) => onChange({ ...value, [key]: e.target.value })}
        />
    );
    return (
        <div className={styles.stack}>
            <div className={styles.dims}>
                {field('length', 'Длина')}
                {field('width', 'Ширина')}
                {field('height', 'Высота')}
            </div>
            <span className={styles.area}>
                {area ? `Площадь пола ≈ ${area.toLocaleString('ru-RU', { maximumFractionDigits: 1 })} м²` : 'Площадь пола появится после ввода длины и ширины'}
            </span>
            <span className={styles.muted}>Нужны для сметы. На саму картинку не влияют.</span>
        </div>
    );
}
