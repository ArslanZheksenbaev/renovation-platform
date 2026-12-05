'use client';

import React from 'react';
import { cx } from '@/components/ui';
import { ROOM_TYPE_LABELS, type DesignRoomType } from '@/types/design.types';
import styles from './design.module.css';

export function RoomTypeChips({ value, onChange }: { value: DesignRoomType | null; onChange: (v: DesignRoomType) => void }) {
    return (
        <div className={styles.chips} role="group" aria-label="Тип комнаты">
            {(Object.keys(ROOM_TYPE_LABELS) as DesignRoomType[]).map((t) => (
                <button
                    key={t}
                    type="button"
                    aria-pressed={value === t}
                    className={cx(styles.chip, value === t && styles.chipActive)}
                    onClick={() => onChange(t)}
                >
                    {ROOM_TYPE_LABELS[t]}
                </button>
            ))}
        </div>
    );
}
