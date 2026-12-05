'use client';

import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useParams } from 'next/navigation';
import { ArrowLeft, Copy, Printer } from 'lucide-react';
import Link from 'next/link';
import { Button } from '@/components/Button';
import { useToast } from '@/components/Toast';
import { Banner, Card, PageHeader, PageLoader } from '@/components/ui';
import { EstimateCategories } from '@/components/design/estimate/EstimateCategories';
import { EstimateParamsPanel } from '@/components/design/estimate/EstimateParamsPanel';
import { EstimateSummary } from '@/components/design/estimate/EstimateSummary';
import { estimateErrorText, fmtNum, shoppingList } from '@/components/design/estimate/estimateFormat';
import s from '@/components/design/estimate/estimate.module.css';
import { estimateApi } from '@/api/estimate.api';
import { useDesignGeneration } from '@/hooks/useDesign';
import { estimateKeys, useEstimate, useEstimateOptions, useRecalculateEstimate } from '@/hooks/useEstimate';
import { useQueryClient } from '@tanstack/react-query';
import { apiErrorCode } from '@/lib/googleAuth';
import { ROOM_TYPE_LABELS } from '@/types/design.types';
import type { Estimate, EstimateParams } from '@/types/estimate.types';

const PRINT_CSS = `@media print {
  header, footer, nav { display: none !important; }
  body { background: #fff !important; }
}`;

export default function EstimatePage() {
    const { id } = useParams<{ id: string }>();
    const toast = useToast();
    const qc = useQueryClient();
    const gen = useDesignGeneration(id);
    const options = useEstimateOptions();
    const est = useEstimate(id);
    const recalc = useRecalculateEstimate(id);

    const [draft, setDraft] = useState<Partial<EstimateParams>>({});
    const [error, setError] = useState<string | null>(null);
    const draftRef = useRef<Partial<EstimateParams>>({});
    const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
    const busy = useRef(false);

    const send = useCallback(async (): Promise<void> => {
        // не отправляем два PUT одновременно: версия сметы должна быть актуальной
        while (busy.current) await new Promise((r) => setTimeout(r, 200));
        busy.current = true;
        const sent = draftRef.current;
        try {
            for (let attempt = 0; attempt < 2; attempt++) {
                const cur = qc.getQueryData<Estimate>(estimateKeys.detail(id));
                if (!cur) return;
                try {
                    const body = { ...cur.params, ...sent };
                    // пустое поле фартука = вернуть длину по умолчанию (длинная стена), backend трактует null как «оставить»
                    if (sent.apronLengthM === null) body.apronLengthM = Math.max(cur.room.lengthM, cur.room.widthM);
                    await recalc.mutateAsync({ ...body, version: cur.version });
                    setError(null);
                    if (draftRef.current === sent) {
                        draftRef.current = {};
                        setDraft({});
                    }
                    return;
                } catch (err) {
                    if (['ESTIMATE_003', 'CONCURRENT_MODIFICATION'].includes(apiErrorCode(err).code ?? '') && attempt === 0) {
                        // версия устарела: подтягиваем свежую смету и отправляем ещё раз
                        try {
                            qc.setQueryData(estimateKeys.detail(id), await estimateApi.get(id));
                            continue;
                        } catch {
                            /* покажем исходную ошибку */
                        }
                    }
                    setError(estimateErrorText(err));
                    return;
                }
            }
        } finally {
            busy.current = false;
        }
    }, [recalc, id, qc]);

    useEffect(() => () => { if (timer.current) clearTimeout(timer.current); }, []);

    const onChange = (patch: Partial<EstimateParams>) => {
        draftRef.current = { ...draftRef.current, ...patch };
        setDraft(draftRef.current);
        if (timer.current) clearTimeout(timer.current);
        timer.current = setTimeout(() => void send(), 500);
    };

    const crumbs = [{ label: 'Дизайн', href: '/design' }, { label: 'Генерация', href: `/design/${id}` }, { label: 'Смета' }];
    const back = <Button size="sm" href={`/design/${id}`}>К дизайну</Button>;

    if (est.isLoading || gen.isLoading) return <div className="container"><PageLoader /></div>;

    if (est.isError || !est.data) {
        const { code } = apiErrorCode(est.error);
        return (
            <div className="container">
                <PageHeader title="Смета" crumbs={crumbs} />
                {code === 'ESTIMATE_001' ? (
                    <Banner tone="warning" action={back}>Смету можно рассчитать, когда дизайн готов. Дождитесь окончания генерации.</Banner>
                ) : (
                    <Banner tone="danger" action={<>{code === 'DESIGN_404' ? back : <Button size="sm" onClick={() => est.refetch()}>Повторить</Button>}</>}>
                        {estimateErrorText(est.error, 'Не удалось загрузить смету.')}
                    </Banner>
                )}
            </div>
        );
    }

    const e = est.data;
    const g = gen.data;
    const params: EstimateParams = { ...e.params, ...draft };
    const updating = recalc.isPending || Object.keys(draft).length > 0;
    const thumb = g?.resultUrl ?? g?.sourceUrl ?? null;

    const copy = async () => {
        try {
            await navigator.clipboard.writeText(shoppingList(e));
            toast.success('Список покупок скопирован');
        } catch {
            toast.error('Не удалось скопировать');
        }
    };

    return (
        <div className="container">
            <style>{PRINT_CSS}</style>
            <PageHeader title="Смета по дизайну" crumbs={crumbs} />
            <div className={s.page}>
                <div className={s.head}>
                    {thumb && (
                        // eslint-disable-next-line @next/next/no-img-element
                        <img className={s.thumb} src={thumb} alt="" />
                    )}
                    <div className={s.headText}>
                        {g && <span className={s.headTitle}>{g.style.name} · {ROOM_TYPE_LABELS[g.roomType] ?? g.roomType}</span>}
                        <span>{e.room.lengthM} × {e.room.widthM} × {e.room.heightM} м</span>
                        <span className={s.muted}>
                            пол {fmtNum(e.room.floorAreaM2)} м² · стены {fmtNum(e.room.wallAreaM2)} м²
                        </span>
                        <Link className={`${s.muted} ${s.noPrint}`} href={`/design/${id}`}>
                            <ArrowLeft size={12} style={{ verticalAlign: '-1px' }} /> К дизайну
                        </Link>
                    </div>
                </div>

                {error && <Banner tone="danger" className={s.noPrint}>{error}</Banner>}

                <div className={s.layout}>
                    <div className={`${s.side} ${s.noPrint}`}>
                        {options.data ? (
                            <EstimateParamsPanel params={params} options={options.data} roomType={g?.roomType} perimeterM={e.room.perimeterM} onChange={onChange} />
                        ) : options.isError ? (
                            <Banner tone="danger" action={<Button size="sm" onClick={() => options.refetch()}>Повторить</Button>}>Не удалось загрузить параметры.</Banner>
                        ) : (
                            <Card><PageLoader /></Card>
                        )}
                    </div>

                    <div className={s.main}>
                        <EstimateSummary
                            estimate={e}
                            options={options.data}
                            updating={updating}
                            onRecalc={() => {
                                if (timer.current) clearTimeout(timer.current);
                                void send();
                            }}
                        />
                        <div className={updating ? s.updating : undefined}>
                            {e.categories.length ? (
                                <EstimateCategories categories={e.categories} tier={e.params.tier} />
                            ) : (
                                <Banner tone="info">Все категории исключены из сметы. Включите хотя бы одну в параметрах.</Banner>
                            )}
                        </div>

                        <Banner tone="warning" title="Не учтено в смете">
                            <ul className={s.notIn}>
                                {e.notInCatalog.map((n, i) => <li key={i}>{n}</li>)}
                                <li>мебель, техника, сантехника, черновая электрика</li>
                            </ul>
                        </Banner>

                        <div className={`${s.actions} ${s.noPrint}`}>
                            <Button icon={<Copy size={16} />} onClick={copy}>Скопировать список покупок</Button>
                            <Button variant="secondary" icon={<Printer size={16} />} onClick={() => window.print()}>Печать</Button>
                        </div>
                    </div>
                </div>
            </div>
        </div>
    );
}
