'use client';

import React, { useEffect, useState } from 'react';
import { Camera, Plus, Trash2 } from 'lucide-react';
import { milestonesApi } from '@/api/milestones.api';
import type { CriteriaTemplate, CriterionInput } from '@/types/order.types';
import styles from './CriteriaEditor.module.css';

export const MAX_CRITERION_LENGTH = 300;

interface CriteriaEditorProps {
    value: CriterionInput[];
    onChange: (criteria: CriterionInput[]) => void;
}

/** Есть ли у этапа хотя бы один непустой критерий */
export function hasCriteria(criteria?: CriterionInput[]): boolean {
    return !!criteria && criteria.some((c) => c.text.trim().length > 0);
}

/** Только непустые критерии, обрезанные по краям */
export function cleanCriteria(criteria?: CriterionInput[]): CriterionInput[] {
    return (criteria ?? [])
        .map((c) => ({ text: c.text.trim(), photoRequired: c.photoRequired }))
        .filter((c) => c.text.length > 0);
}

let templatesCache: CriteriaTemplate[] | null = null;

/**
 * Редактор критериев приёмки этапа: текст до 300 символов, флаг «нужно фото»,
 * готовые шаблоны для типовых работ (стяжка, плитка, электрика).
 */
export function CriteriaEditor({ value, onChange }: CriteriaEditorProps) {
    const [templates, setTemplates] = useState<CriteriaTemplate[]>(templatesCache ?? []);

    useEffect(() => {
        if (templatesCache) return;
        milestonesApi
            .getCriteriaTemplates()
            .then((t) => {
                templatesCache = t;
                setTemplates(t);
            })
            .catch(() => undefined);
    }, []);

    const update = (index: number, patch: Partial<CriterionInput>) =>
        onChange(value.map((c, i) => (i === index ? { ...c, ...patch } : c)));

    const applyTemplate = (code: string) => {
        const template = templates.find((t) => t.code === code);
        if (!template) return;
        const existing = value.filter((c) => c.text.trim());
        onChange([...existing, ...template.criteria]);
    };

    return (
        <div className={styles.editor}>
            {value.map((c, i) => (
                <div key={i} className={styles.row}>
                    <textarea
                        className={styles.text}
                        value={c.text}
                        maxLength={MAX_CRITERION_LENGTH}
                        rows={2}
                        placeholder="Например: перепад не более 2 мм на 2 м"
                        onChange={(e) => update(i, { text: e.target.value })}
                    />
                    <div className={styles.rowActions}>
                        <label className={styles.photo} title="Бригада обязана приложить фото к этому критерию">
                            <input
                                type="checkbox"
                                checked={c.photoRequired}
                                onChange={(e) => update(i, { photoRequired: e.target.checked })}
                            />
                            <Camera size={14} /> фото
                        </label>
                        <button
                            type="button"
                            className={styles.remove}
                            aria-label="Удалить критерий"
                            onClick={() => onChange(value.filter((_, j) => j !== i))}
                        >
                            <Trash2 size={14} />
                        </button>
                    </div>
                </div>
            ))}

            <div className={styles.footer}>
                <button
                    type="button"
                    className={styles.add}
                    onClick={() => onChange([...value, { text: '', photoRequired: false }])}
                >
                    <Plus size={14} /> Добавить критерий
                </button>
                {templates.length > 0 && (
                    <select
                        className={styles.template}
                        value=""
                        onChange={(e) => applyTemplate(e.target.value)}
                    >
                        <option value="">Шаблон…</option>
                        {templates.map((t) => (
                            <option key={t.code} value={t.code}>{t.title}</option>
                        ))}
                    </select>
                )}
            </div>
        </div>
    );
}

export default CriteriaEditor;
