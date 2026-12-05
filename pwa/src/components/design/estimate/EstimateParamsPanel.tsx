'use client';

import React, { useState } from 'react';
import { ChevronDown, Minus, Plus } from 'lucide-react';
import { Card, Checkbox, Input, Select } from '@/components/ui';
import type { DesignRoomType } from '@/types/design.types';
import type { EstimateCategoryCode, EstimateOptions, EstimateParams } from '@/types/estimate.types';
import s from './estimate.module.css';

const CATEGORIES: { code: EstimateCategoryCode; label: string }[] = [
    { code: 'FLOOR', label: 'Пол' },
    { code: 'WALLS', label: 'Стены' },
    { code: 'CEILING', label: 'Потолок' },
    { code: 'BASEBOARD', label: 'Плинтус' },
    { code: 'LIGHTING', label: 'Освещение' },
];

function Stepper({ label, value, onChange }: { label: string; value: number; onChange: (v: number) => void }) {
    return (
        <div className={s.group}>
            <span className={s.groupLabel}>{label}</span>
            <div className={s.stepper}>
                <button type="button" className={s.stepBtn} aria-label={`${label}: меньше`} disabled={value <= 0} onClick={() => onChange(value - 1)}><Minus size={16} /></button>
                <span className={s.stepVal}>{value}</span>
                <button type="button" className={s.stepBtn} aria-label={`${label}: больше`} disabled={value >= 4} onClick={() => onChange(value + 1)}><Plus size={16} /></button>
            </div>
        </div>
    );
}

export function EstimateParamsPanel({
    params,
    options,
    roomType,
    perimeterM,
    onChange,
}: {
    params: EstimateParams;
    options: EstimateOptions;
    roomType: DesignRoomType | undefined;
    perimeterM: number;
    onChange: (patch: Partial<EstimateParams>) => void;
}) {
    // на мобильном после первого расчёта блок свёрнут
    const [open, setOpen] = useState(false);
    const [apron, setApron] = useState<string | null>(null);
    const tierHint = options.tiers.find((t) => t.code === params.tier)?.hint;

    const apronShown = apron ?? (params.apronLengthM != null ? String(params.apronLengthM) : '');
    const apronNum = Number(apronShown.replace(',', '.'));
    const apronError = apronShown !== '' && (!Number.isFinite(apronNum) || apronNum < 0 || apronNum > perimeterM) ? `От 0 до ${perimeterM} м` : undefined;

    const toggleCat = (code: EstimateCategoryCode, on: boolean) => {
        const set = new Set(params.excludedCategories);
        if (on) set.delete(code);
        else set.add(code);
        onChange({ excludedCategories: Array.from(set) });
    };

    return (
        <Card>
            <div className={s.params}>
                <button type="button" className={s.paramsToggle} aria-expanded={open} onClick={() => setOpen((v) => !v)}>
                    Параметры сметы
                    <ChevronDown size={18} className={`${s.chev} ${open ? s.chevOpen : ''}`} style={open ? { transform: 'rotate(180deg)' } : undefined} />
                </button>
                <div className={`${s.params} ${open ? '' : s.paramsCollapsed}`}>
                    <div className={s.group}>
                        <span className={s.groupLabel}>Уровень цен</span>
                        <div className={s.tiers} role="radiogroup" aria-label="Уровень цен">
                            {options.tiers.map((t) => (
                                <button
                                    key={t.code}
                                    type="button"
                                    role="radio"
                                    aria-checked={params.tier === t.code}
                                    className={`${s.tier} ${params.tier === t.code ? s.tierActive : ''}`}
                                    onClick={() => onChange({ tier: t.code })}
                                >
                                    {t.name}
                                </button>
                            ))}
                        </div>
                        {tierHint && <span className={s.muted}>{tierHint}</span>}
                        <span className={s.muted}>Уровень влияет на ламинат, керамогранит, обои и краску.</span>
                    </div>

                    <Select label="Город" value={params.city} onChange={(e) => onChange({ city: e.target.value })}>
                        {!options.cities.includes(params.city) && <option value={params.city}>{params.city}</option>}
                        {options.cities.map((c) => <option key={c} value={c}>{c}</option>)}
                    </Select>

                    <div className={s.group}>
                        <span className={s.groupLabel}>Состояние помещения</span>
                        <div className={s.chips}>
                            {options.roomConditions.map((c) => (
                                <button
                                    key={c.code}
                                    type="button"
                                    className={`${s.chip} ${params.roomCondition === c.code ? s.chipActive : ''}`}
                                    aria-pressed={params.roomCondition === c.code}
                                    onClick={() => onChange({ roomCondition: c.code })}
                                >
                                    {c.name}
                                </button>
                            ))}
                        </div>
                    </div>

                    <div className={s.steppers}>
                        <Stepper label="Двери" value={params.doors} onChange={(v) => onChange({ doors: v })} />
                        <Stepper label="Окна" value={params.windows} onChange={(v) => onChange({ windows: v })} />
                    </div>

                    {roomType === 'KITCHEN' && (
                        <Input
                            label="Длина фартука, м"
                            type="text"
                            inputMode="decimal"
                            placeholder="по умолчанию — длинная стена"
                            value={apronShown}
                            error={apronError}
                            onChange={(e) => setApron(e.target.value)}
                            onBlur={() => {
                                if (apron === null || apronError) return;
                                onChange({ apronLengthM: apron.trim() === '' ? null : apronNum });
                                setApron(null);
                            }}
                        />
                    )}

                    <div className={s.group}>
                        <span className={s.groupLabel}>Что считать</span>
                        <div className={s.checks}>
                            {CATEGORIES.map((c) => (
                                <Checkbox key={c.code} label={c.label} checked={!params.excludedCategories.includes(c.code)} onChange={(e) => toggleCat(c.code, e.target.checked)} />
                            ))}
                            <Checkbox label="Учитывать работы" checked={params.includeWorks} onChange={(e) => onChange({ includeWorks: e.target.checked })} />
                            <Checkbox label={`Запас на непредвиденное (${options.reservePct}%)`} checked={params.includeReserve} onChange={(e) => onChange({ includeReserve: e.target.checked })} />
                        </div>
                    </div>
                </div>
            </div>
        </Card>
    );
}
