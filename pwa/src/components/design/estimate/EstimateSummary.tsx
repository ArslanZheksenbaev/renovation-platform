'use client';

import React from 'react';
import { Banner, Card, Spinner } from '@/components/ui';
import { Button } from '@/components/Button';
import { formatDateShort, plural } from '@/utils/format';
import type { Estimate, EstimateOptions } from '@/types/estimate.types';
import { CATEGORY_COLORS, fmtMln, fmtMoney } from './estimateFormat';
import s from './estimate.module.css';

export function EstimateSummary({
    estimate,
    options,
    updating,
    onRecalc,
}: {
    estimate: Estimate;
    options?: EstimateOptions;
    updating: boolean;
    onRecalc: () => void;
}) {
    const { totals, categories } = estimate;
    const parts = categories.map((c) => ({ code: c.category, name: c.categoryName, sum: c.materialsTotal + c.worksTotal }));
    const partsTotal = parts.reduce((a, p) => a + p.sum, 0);
    const shops = options?.priceShops.length ?? 0;

    return (
        <div className={s.summary}>
            {estimate.pricesOutdated && (
                <Banner
                    tone="warning"
                    title="Цены обновились"
                    action={<Button size="sm" isLoading={updating} onClick={onRecalc}>Пересчитать</Button>}
                >
                    С момента расчёта цены материалов изменились. Пересчитайте смету.
                </Banner>
            )}
            {estimate.incomplete && (
                <Banner tone="warning" title="Смета неполная">
                    Для части позиций цена уточняется, они не вошли в итог. Точную стоимость назовёт бригада.
                </Banner>
            )}
            <Card>
                <div className={s.summary}>
                    {updating && <span className={s.busy}><Spinner /> Пересчитываем…</span>}
                    <div className={updating ? s.updating : undefined}>
                        <div className={s.muted}>Ориентировочная стоимость</div>
                        <div className={s.grand}>≈ {fmtMoney(totals.grand)}</div>
                        <div className={s.range}>от {fmtMln(totals.rangeFrom)} до {fmtMln(totals.rangeTo)} млн ₸</div>
                    </div>
                    <div className={`${s.split} ${updating ? s.updating : ''}`}>
                        <div className={s.splitItem}><span className={s.splitLabel}>Материалы</span><span className={s.splitValue}>{fmtMoney(totals.materials)}</span></div>
                        <div className={s.splitItem}><span className={s.splitLabel}>Работы</span><span className={s.splitValue}>{fmtMoney(totals.works)}</span></div>
                        <div className={s.splitItem}><span className={s.splitLabel}>Запас</span><span className={s.splitValue}>{fmtMoney(totals.reserve)}</span></div>
                    </div>
                    {partsTotal > 0 && (
                        <div className={updating ? s.updating : undefined}>
                            <div className={s.bar} role="img" aria-label="Доли категорий в стоимости">
                                {parts.filter((p) => p.sum > 0).map((p) => (
                                    <span key={p.code} className={s.barSeg} style={{ width: `${(p.sum / partsTotal) * 100}%`, background: CATEGORY_COLORS[p.code] }} />
                                ))}
                            </div>
                            <div className={s.legend} style={{ marginTop: 8 }}>
                                {parts.map((p) => (
                                    <span key={p.code} className={s.legendItem}>
                                        <span className={s.dot} style={{ background: CATEGORY_COLORS[p.code] }} />
                                        {p.name}{partsTotal > 0 ? ` ${Math.round((p.sum / partsTotal) * 100)}%` : ''}
                                    </span>
                                ))}
                            </div>
                        </div>
                    )}
                    <p className={s.note}>Ориентировочная смета по медианным ценам магазинов. Точную стоимость назовёт бригада после замера.</p>
                    {estimate.pricesCollectedAt && shops > 0 && (
                        <p className={s.muted}>
                            Цены {plural(shops, 'магазина', 'магазинов', 'магазинов')} на {formatDateShort(estimate.pricesCollectedAt)}
                        </p>
                    )}
                    {estimate.pricesCollectedAt && shops === 0 && (
                        <p className={s.muted}>Цены на {formatDateShort(estimate.pricesCollectedAt)}</p>
                    )}
                </div>
            </Card>
        </div>
    );
}
