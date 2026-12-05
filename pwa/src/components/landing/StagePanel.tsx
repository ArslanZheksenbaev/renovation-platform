import React from 'react';
import { Badge } from '@/components/ui';
import { t } from './landing.texts';
import styles from './landing.module.css';

export type StageState = 'pending' | 'review' | 'accepted';

const TONE = { pending: 'neutral', review: 'info', accepted: 'success' } as const;

/** Панель этапов дома. Статусы приходят снаружи (этап 2: синхронно со сценой), по умолчанию все «Ожидает». */
export function StagePanel({ states, percent: percentProp }: { states?: StageState[]; percent?: number }) {
    const names = t.stagePanel.stages;
    const accepted = names.filter((_, i) => (states?.[i] ?? 'pending') === 'accepted').length;
    const percent = percentProp ?? Math.round((accepted / names.length) * 100);

    return (
        <div className={styles.stagePanel}>
            <p className={styles.stagePanelTitle}>{t.stagePanel.title}</p>
            <ol className={styles.stageList}>
                {names.map((name, i) => {
                    const state = states?.[i] ?? 'pending';
                    return (
                        <li key={name} className={`${styles.stageItem} ${state === 'review' ? styles.stageItemActive : ''}`}>
                            <span className={styles.stageNum}>{i + 1}</span>
                            <span className={styles.stageName}>{name}</span>
                            <Badge tone={TONE[state]} size="sm">{t.stagePanel.status[state]}</Badge>
                        </li>
                    );
                })}
            </ol>
            <div
                className={styles.progress}
                role="progressbar"
                aria-label={t.stagePanel.progressLabel}
                aria-valuemin={0}
                aria-valuemax={100}
                aria-valuenow={percent}
            >
                <span style={{ width: `${percent}%` }} />
            </div>
            <p className={styles.progressMeta}>{percent}%</p>
        </div>
    );
}
