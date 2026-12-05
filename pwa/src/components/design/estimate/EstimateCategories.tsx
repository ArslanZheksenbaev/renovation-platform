'use client';

import React, { useState } from 'react';
import { ChevronRight } from 'lucide-react';
import { Badge } from '@/components/ui';
import type { EstimateCategory, EstimateLine, EstimateTier } from '@/types/estimate.types';
import { fmtMoney, fmtNum, unitLabel } from './estimateFormat';
import s from './estimate.module.css';

/** Какую цену магазинов взял уровень сметы (п. 4.3): min / медиана / max медиан магазинов */
const TIER_PRICE: Record<EstimateTier, string> = {
    ECONOMY: 'самая низкая из медиан',
    STANDARD: 'медиана',
    PREMIUM: 'самая высокая из медиан',
};

function Line({ line, tier }: { line: EstimateLine; tier: EstimateTier }) {
    const u = unitLabel(line.unit);
    const info = line.priceInfo;
    return (
        <div className={s.line}>
            <div className={s.lineTop}>
                <span className={s.lineName}>
                    {line.name}
                    {line.prep && <Badge size="sm" tone="neutral">подготовка</Badge>}
                    {line.fromPrompt && <Badge size="sm" tone="info">по вашему запросу</Badge>}
                    {line.priceSource === 'NONE' && <Badge size="sm" tone="warning">цена уточняется</Badge>}
                </span>
                <span className={s.lineTotal}>{line.total != null ? fmtMoney(line.total) : '—'}</span>
            </div>
            <div className={s.lineSub}>
                {fmtNum(line.quantity)} {u}{line.unitPrice != null ? ` × ${fmtMoney(line.unitPrice)}` : ''}
            </div>
            {line.priceSource === 'PARSER' && info && (
                <div className={s.lineSource}>
                    {TIER_PRICE[tier]} {info.shops} {info.shops === 1 ? 'магазина' : 'магазинов'}, разброс от {fmtNum(info.min)} до {fmtMoney(info.max)}/{u}
                </div>
            )}
        </div>
    );
}

function head(c: EstimateCategory): string {
    const sum = fmtMoney(c.materialsTotal + c.worksTotal);
    if (c.materialsPerUnit == null || !c.measureUnit) return sum;
    const per = fmtMoney((c.materialsPerUnit ?? 0) + (c.worksPerUnit ?? 0));
    return `${sum} · ${per}/${unitLabel(c.measureUnit)}`;
}

function Category({ c, defaultOpen, tier }: { c: EstimateCategory; defaultOpen: boolean; tier: EstimateTier }) {
    const [open, setOpen] = useState(defaultOpen);
    const materials = c.lines.filter((l) => l.kind === 'MATERIAL');
    const works = c.lines.filter((l) => l.kind === 'WORK');
    const [sum, ...rest] = head(c).split(' · ');
    return (
        <div className={s.cat}>
            <button type="button" className={s.catHead} aria-expanded={open} onClick={() => setOpen((v) => !v)}>
                <span className={s.catTitle}>
                    <span className={s.catName}>{c.categoryName}</span>
                    <span className={s.catSum}>{sum}</span>
                    {rest.length > 0 && <span className={s.catUnit}>{rest.join(' · ')}</span>}
                </span>
                <ChevronRight size={18} className={`${s.chev} ${open ? s.chevOpen : ''}`} />
            </button>
            {open && (
                <div className={s.catBody}>
                    {materials.length > 0 && (
                        <div>
                            <div className={s.groupTitle}>Материалы · {fmtMoney(c.materialsTotal)}</div>
                            {materials.map((l, i) => <Line key={`m${i}${l.itemCode}`} line={l} tier={tier} />)}
                        </div>
                    )}
                    {works.length > 0 && (
                        <div>
                            <div className={s.groupTitle}>Работы · {fmtMoney(c.worksTotal)}</div>
                            {works.map((l, i) => <Line key={`w${i}${l.itemCode}`} line={l} tier={tier} />)}
                        </div>
                    )}
                </div>
            )}
        </div>
    );
}

export function EstimateCategories({ categories, tier }: { categories: EstimateCategory[]; tier: EstimateTier }) {
    return (
        <div className={s.main}>
            {categories.map((c, i) => <Category key={c.category} c={c} defaultOpen={i === 0} tier={tier} />)}
        </div>
    );
}
