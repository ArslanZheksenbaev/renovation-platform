'use client';

import React, { useEffect, useState } from 'react';
import { Button } from '@/components/Button';
import { ConfirmModal } from '@/components/Modal';
import { useToast } from '@/components/Toast';
import { Badge, Banner, Card, Empty, Input, PageHeader, PageLoader, Select, Table, Tabs } from '@/components/ui';
import { estimateErrorText, fmtMoney, fmtNum, unitLabel } from '@/components/design/estimate/estimateFormat';
import {
    useAdminItems,
    useImportPrices,
    useParserPrices,
    usePriceImports,
    useRegions,
    useSetManualPrice,
    useSetRegion,
} from '@/hooks/useEstimate';
import { formatDateShort, formatDateTime } from '@/utils/format';
import type { AdminEstimateItem, EstimateRegion, PriceImportResult, PriceImportStatus } from '@/types/estimate.types';

type Tab = 'import' | 'items' | 'regions';

const CATEGORY_NAMES: Record<string, string> = {
    laminate: 'Ламинат',
    porcelain_tile: 'Керамогранит',
    wallpaper: 'Обои',
    paint: 'Краска',
};
const catName = (c: string) => CATEGORY_NAMES[c] ?? c;

const STATUS: Record<PriceImportStatus, { label: string; tone: 'success' | 'neutral' | 'warning' | 'info' }> = {
    APPLIED: { label: 'Применится', tone: 'success' },
    UNCHANGED: { label: 'Без изменений', tone: 'neutral' },
    SKIPPED_LOW_SOURCES: { label: 'Мало магазинов', tone: 'warning' },
    SKIPPED_OLDER: { label: 'Прогон старше текущего', tone: 'warning' },
    UNKNOWN_CATEGORY: { label: 'Неизвестная категория', tone: 'warning' },
};

const SOURCE_LABELS = { PARSER: 'парсер', MANUAL: 'вручную', NONE: 'нет цены' } as const;

// ─── Импорт ───────────────────────────────────────────────
function ImportTab() {
    const toast = useToast();
    const [summary, setSummary] = useState<File | null>(null);
    const [meta, setMeta] = useState<File | null>(null);
    const [preview, setPreview] = useState<PriceImportResult | null>(null);
    const [confirm, setConfirm] = useState(false);
    const [error, setError] = useState<string | null>(null);
    const imp = useImportPrices();
    const prices = useParserPrices();
    const history = usePriceImports();

    const reset = () => { setPreview(null); setError(null); };

    const check = () => {
        if (!summary) return;
        setError(null);
        imp.mutate({ summary, meta, dryRun: true }, {
            onSuccess: setPreview,
            onError: (err) => { setPreview(null); setError(estimateErrorText(err, 'Не удалось проверить файл')); },
        });
    };

    const apply = () => {
        if (!summary) return;
        imp.mutate({ summary, meta, dryRun: false }, {
            onSuccess: () => {
                toast.success('Цены применены');
                setConfirm(false);
                setPreview(null);
                setSummary(null);
                setMeta(null);
            },
            onError: (err) => {
                setConfirm(false);
                setError(estimateErrorText(err, 'Не удалось применить цены'));
            },
        });
    };

    const willApply = preview?.categories.some((c) => c.status === 'APPLIED') ?? false;

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 'var(--space-lg)' }}>
            <Card title="Импорт цен парсера" subtitle="Загрузите summary.json прогона парсера. run_meta.json необязателен: из него берутся дата и номер прогона.">
                <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                    <div>
                        <label style={{ display: 'block', fontSize: 13, fontWeight: 600, marginBottom: 4 }}>summary.json</label>
                        <input type="file" accept=".json,application/json" onChange={(e) => { setSummary(e.target.files?.[0] ?? null); reset(); }} />
                    </div>
                    <div>
                        <label style={{ display: 'block', fontSize: 13, fontWeight: 600, marginBottom: 4 }}>run_meta.json (необязательно)</label>
                        <input type="file" accept=".json,application/json" onChange={(e) => { setMeta(e.target.files?.[0] ?? null); reset(); }} />
                    </div>
                    <div><Button onClick={check} disabled={!summary} isLoading={imp.isPending && !confirm}>Проверить</Button></div>
                    {error && <Banner tone="danger">{error}</Banner>}
                </div>
            </Card>

            {preview && (
                <Card title={`Предпросмотр · прогон ${preview.runId}`} subtitle={`Дата цен: ${formatDateShort(preview.collectedAt)}`}>
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                        <Table>
                            <thead>
                                <tr><th>Категория</th><th>Было, ₸/м²</th><th>Стало, ₸/м²</th><th>Изменение</th><th>Магазинов</th><th>Статус</th></tr>
                            </thead>
                            <tbody>
                                {preview.categories.map((c) => {
                                    const st = STATUS[c.status] ?? { label: c.status, tone: 'neutral' as const };
                                    return (
                                        <tr key={c.category}>
                                            <td>{catName(c.category)}</td>
                                            <td className="tabular">{c.old ? fmtNum(c.old.median) : '—'}</td>
                                            <td className="tabular">{c.new ? fmtNum(c.new.median) : '—'}</td>
                                            <td className="tabular" style={c.changePct != null && Math.abs(c.changePct) > 40 ? { color: 'var(--danger)', fontWeight: 600 } : undefined}>
                                                {c.changePct != null ? `${c.changePct > 0 ? '+' : ''}${fmtNum(c.changePct)}%` : '—'}
                                            </td>
                                            <td className="tabular">{c.new?.nSources ?? '—'}</td>
                                            <td><Badge tone={st.tone} size="sm">{st.label}</Badge></td>
                                        </tr>
                                    );
                                })}
                            </tbody>
                        </Table>
                        {preview.warnings.length > 0 && (
                            <Banner tone="warning" title="Предупреждения">
                                <ul style={{ margin: 0, paddingLeft: 20 }}>{preview.warnings.map((w, i) => <li key={i}>{w}</li>)}</ul>
                            </Banner>
                        )}
                        <div><Button onClick={() => setConfirm(true)} disabled={!willApply}>Применить</Button></div>
                    </div>
                </Card>
            )}

            <Card title="Текущие цены парсера">
                {prices.isLoading ? <PageLoader /> : prices.isError ? (
                    <Banner tone="danger">Не удалось загрузить цены.</Banner>
                ) : !prices.data?.length ? (
                    <Empty title="Цен пока нет" />
                ) : (
                    <Table>
                        <thead>
                            <tr><th>Категория</th><th>Медиана</th><th>Мин</th><th>Макс</th><th>Медианы по магазинам</th><th>Дата</th></tr>
                        </thead>
                        <tbody>
                            {prices.data.map((p) => (
                                <tr key={p.category}>
                                    <td>{catName(p.category)}</td>
                                    <td className="tabular">{fmtNum(p.median)}</td>
                                    <td className="tabular">{fmtNum(p.min)}</td>
                                    <td className="tabular">{fmtNum(p.max)}</td>
                                    <td>{Object.entries(p.perSiteMedian ?? {}).map(([k, v]) => `${k}: ${fmtNum(v)}`).join(', ')}</td>
                                    <td className="tabular">
                                        {formatDateShort(p.collectedAt)} {p.outdated && <Badge tone="danger" size="sm">устарело</Badge>}
                                    </td>
                                </tr>
                            ))}
                        </tbody>
                    </Table>
                )}
            </Card>

            <Card title="История импортов">
                {history.isLoading ? <PageLoader /> : !history.data?.length ? (
                    <Empty title="Импортов ещё не было" />
                ) : (
                    <Table>
                        <thead>
                            <tr><th>Прогон</th><th>Версия парсера</th><th>Дата цен</th><th>Импортирован</th><th>Кем</th></tr>
                        </thead>
                        <tbody>
                            {history.data.map((h) => (
                                <tr key={h.runId}>
                                    <td>{h.runId}</td>
                                    <td>{h.parserVersion ?? '—'}</td>
                                    <td className="tabular">{formatDateShort(h.collectedAt)}</td>
                                    <td className="tabular">{formatDateTime(h.importedAt)}</td>
                                    <td>{h.importedByName ?? '—'}</td>
                                </tr>
                            ))}
                        </tbody>
                    </Table>
                )}
            </Card>

            <ConfirmModal
                isOpen={confirm}
                onClose={() => setConfirm(false)}
                onConfirm={apply}
                title="Применить цены?"
                message="Цены парсера обновятся для новых расчётов. Уже сохранённые сметы не изменятся, но у них появится пометка «Цены обновились»."
                confirmLabel="Применить"
                isLoading={imp.isPending}
            />
        </div>
    );
}

// ─── Позиции ──────────────────────────────────────────────
function ItemRow({ item }: { item: AdminEstimateItem }) {
    const toast = useToast();
    const save = useSetManualPrice();
    const [val, setVal] = useState<string | null>(null);
    const shown = val ?? (item.manualPrice != null ? String(item.manualPrice) : '');
    const num = shown.trim() === '' ? null : Number(shown.replace(/\s/g, ''));
    const invalid = num !== null && (!Number.isInteger(num) || num < 0);

    const commit = () => {
        if (val === null) return;
        if (invalid || num === item.manualPrice) { setVal(null); return; }
        save.mutate({ code: item.code, manualPrice: num }, {
            onSuccess: () => { toast.success('Цена сохранена'); setVal(null); },
            onError: (err) => toast.error(estimateErrorText(err, 'Не удалось сохранить цену')),
        });
    };

    return (
        <tr>
            <td><div>{item.nameRu}</div><div className="muted" style={{ fontSize: 12 }}>{item.code}</div></td>
            <td>{item.kind === 'MATERIAL' ? 'Материал' : 'Работа'}</td>
            <td>{unitLabel(item.unit)}</td>
            <td style={{ minWidth: 150 }}>
                <input
                    type="text"
                    inputMode="numeric"
                    aria-label={`Ручная цена: ${item.nameRu}`}
                    placeholder="нет"
                    value={shown}
                    disabled={save.isPending}
                    onChange={(e) => setVal(e.target.value)}
                    onBlur={commit}
                    onKeyDown={(e) => { if (e.key === 'Enter') (e.target as HTMLInputElement).blur(); }}
                    style={{ width: 110, padding: '6px 8px', border: `1px solid ${invalid ? 'var(--danger)' : 'var(--border)'}`, borderRadius: 'var(--radius-sm)' }}
                />
            </td>
            <td className="tabular">{item.effectivePrice != null ? fmtMoney(item.effectivePrice) : '—'}</td>
            <td>
                <Badge size="sm" tone={item.effectiveSource === 'PARSER' ? 'info' : item.effectiveSource === 'MANUAL' ? 'success' : 'warning'}>
                    {SOURCE_LABELS[item.effectiveSource] ?? item.effectiveSource}
                </Badge>
            </td>
        </tr>
    );
}

function ItemsTab() {
    const [q, setQ] = useState('');
    const [debounced, setDebounced] = useState('');
    const [kind, setKind] = useState<'' | 'MATERIAL' | 'WORK'>('');
    useEffect(() => {
        const t = setTimeout(() => setDebounced(q.trim()), 300);
        return () => clearTimeout(t);
    }, [q]);
    const { data, isLoading, isError } = useAdminItems(kind, debounced);

    return (
        <Card>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: 12 }}>
                    <Input label="Поиск" placeholder="название или код" value={q} onChange={(e) => setQ(e.target.value)} className="grow" style={{ minWidth: 200 }} />
                    <Select label="Тип" value={kind} onChange={(e) => setKind(e.target.value as '' | 'MATERIAL' | 'WORK')}>
                        <option value="">Все</option>
                        <option value="MATERIAL">Материалы</option>
                        <option value="WORK">Работы</option>
                    </Select>
                </div>
                <p style={{ margin: 0, fontSize: 13, color: 'var(--text-secondary)' }}>
                    Ручная цена в ₸ за единицу позиции. Пустое поле снимает цену. Сохраняется при выходе из поля или по Enter. У позиций с ценой парсера ручная цена нужна как запасная.
                </p>
                {isLoading ? <PageLoader /> : isError ? (
                    <Banner tone="danger">Не удалось загрузить позиции.</Banner>
                ) : !data?.length ? (
                    <Empty title="Ничего не найдено" />
                ) : (
                    <Table>
                        <thead>
                            <tr><th>Позиция</th><th>Тип</th><th>Ед.</th><th>Ручная цена, ₸</th><th>Действует</th><th>Источник</th></tr>
                        </thead>
                        <tbody>{data.map((it) => <ItemRow key={it.code} item={it} />)}</tbody>
                    </Table>
                )}
            </div>
        </Card>
    );
}

// ─── Города ───────────────────────────────────────────────
function RegionRow({ region }: { region: EstimateRegion }) {
    const toast = useToast();
    const save = useSetRegion();
    const [m, setM] = useState(String(region.materialsCoef));
    const [w, setW] = useState(String(region.worksCoef));
    const mn = Number(m.replace(',', '.'));
    const wn = Number(w.replace(',', '.'));
    const ok = (n: number) => Number.isFinite(n) && n >= 0.5 && n <= 2;
    const dirty = mn !== region.materialsCoef || wn !== region.worksCoef;

    return (
        <tr>
            <td>{region.city === '*' ? 'Другие города' : region.city}</td>
            <td><Input aria-label={`Материалы: ${region.city}`} inputMode="decimal" value={m} error={ok(mn) ? undefined : '0,50–2,00'} onChange={(e) => setM(e.target.value)} style={{ width: 90 }} /></td>
            <td><Input aria-label={`Работы: ${region.city}`} inputMode="decimal" value={w} error={ok(wn) ? undefined : '0,50–2,00'} onChange={(e) => setW(e.target.value)} style={{ width: 90 }} /></td>
            <td>
                <Button
                    size="sm"
                    disabled={!dirty || !ok(mn) || !ok(wn)}
                    isLoading={save.isPending}
                    onClick={() =>
                        save.mutate({ city: region.city, materialsCoef: mn, worksCoef: wn }, {
                            onSuccess: () => toast.success('Коэффициенты сохранены'),
                            onError: (err) => toast.error(estimateErrorText(err, 'Не удалось сохранить')),
                        })
                    }
                >
                    Сохранить
                </Button>
            </td>
        </tr>
    );
}

function RegionsTab() {
    const { data, isLoading, isError } = useRegions();
    return (
        <Card title="Коэффициенты городов" subtitle="Множитель к ценам материалов и работ. Алматы = 1,00. Допустимо от 0,50 до 2,00.">
            {isLoading ? <PageLoader /> : isError ? (
                <Banner tone="danger">Не удалось загрузить города.</Banner>
            ) : (
                <Table>
                    <thead><tr><th>Город</th><th>Материалы</th><th>Работы</th><th /></tr></thead>
                    <tbody>{data?.map((r) => <RegionRow key={`${r.city}:${r.materialsCoef}:${r.worksCoef}`} region={r} />)}</tbody>
                </Table>
            )}
        </Card>
    );
}

export default function AdminPricesPage() {
    const [tab, setTab] = useState<Tab>('import');
    return (
        <div className="container">
            <PageHeader title="Цены сметы" subtitle="Цены парсера, ручные цены позиций и коэффициенты городов." />
            <div style={{ display: 'flex', flexDirection: 'column', gap: 'var(--space-lg)' }}>
                <Tabs<Tab>
                    value={tab}
                    onChange={setTab}
                    options={[
                        { value: 'import', label: 'Импорт парсера' },
                        { value: 'items', label: 'Позиции' },
                        { value: 'regions', label: 'Города' },
                    ]}
                />
                {tab === 'import' && <ImportTab />}
                {tab === 'items' && <ItemsTab />}
                {tab === 'regions' && <RegionsTab />}
            </div>
        </div>
    );
}
