'use client';

import React from 'react';
import { Badge } from '@/components/ui';
import { MATERIAL_CATEGORY_LABELS, MATERIAL_UNIT_LABELS, type DesignGenerationMaterial } from '@/types/design.types';
import styles from './design.module.css';

const ORDER = ['FLOOR', 'WALLS', 'CEILING', 'BASEBOARD', 'LIGHTING'];

export function MaterialsList({ materials }: { materials: DesignGenerationMaterial[] }) {
    const sorted = [...materials].sort((a, b) => ORDER.indexOf(a.category) - ORDER.indexOf(b.category));
    return (
        <ul className={styles.matList}>
            {sorted.map((m) => (
                <li key={`${m.category}-${m.code}`} className={styles.matRow}>
                    <span className={styles.matCat}>{m.categoryName || MATERIAL_CATEGORY_LABELS[m.category]}</span>
                    <span className={styles.matName}>
                        {m.name}
                        {MATERIAL_UNIT_LABELS[m.unit] && <span className={styles.muted}> · {MATERIAL_UNIT_LABELS[m.unit]}</span>}
                    </span>
                    {m.source === 'PROMPT' ? <Badge tone="info" size="sm">по вашему запросу</Badge> : <span />}
                </li>
            ))}
        </ul>
    );
}
