'use client';

import React, { useState } from 'react';
import { useParams, useRouter } from 'next/navigation';
import { Calculator, Download, Palette, RefreshCw, Trash2 } from 'lucide-react';
import { Button } from '@/components/Button';
import { ConfirmModal } from '@/components/Modal';
import { Banner, Card, DefinitionList, PageHeader, PageLoader, Spinner } from '@/components/ui';
import { useToast } from '@/components/Toast';
import { BeforeAfterSlider } from '@/components/design/BeforeAfterSlider';
import { MaterialsList } from '@/components/design/MaterialsList';
import { designErrorText, designFailure } from '@/components/design/designErrors';
import { useDeleteDesign, useDesignGeneration } from '@/hooks/useDesign';
import { formatDateTime } from '@/utils/format';
import { ROOM_TYPE_LABELS } from '@/types/design.types';
import cs from '@/components/design/design.module.css';
import styles from '../design.module.css';

export default function DesignDetailPage() {
    const { id } = useParams<{ id: string }>();
    const router = useRouter();
    const toast = useToast();
    const { data: g, isLoading, isError, error, refetch, isRefetching } = useDesignGeneration(id);
    const del = useDeleteDesign();
    const [confirmOpen, setConfirmOpen] = useState(false);

    const crumbs = [{ label: 'Дизайн', href: '/design' }, { label: 'Генерация' }];

    if (isLoading) return <div className="container"><PageLoader /></div>;
    if (!g) {
        const notFound = isError && (error as { response?: { status?: number } })?.response?.status === 404;
        if (!notFound) {
            return (
                <div className="container">
                    <PageHeader title="Генерация" crumbs={crumbs} />
                    <Banner tone="danger" action={<Button size="sm" isLoading={isRefetching} onClick={() => refetch()}>Повторить</Button>}>
                        Не удалось загрузить.
                    </Banner>
                </div>
            );
        }
        return (
            <div className="container">
                <PageHeader title="Генерация не найдена" crumbs={crumbs} />
                <Banner tone="danger" action={<Button size="sm" href="/design">К дизайну</Button>}>
                    Такой генерации нет или она принадлежит другому пользователю.
                </Banner>
            </div>
        );
    }

    const active = g.status === 'QUEUED' || g.status === 'PROCESSING';
    const title = `${g.style.name} · ${ROOM_TYPE_LABELS[g.roomType] ?? g.roomType}`;

    const remove = () =>
        del.mutate(g.id, {
            onSuccess: () => {
                toast.success('Генерация удалена');
                router.replace('/design');
            },
            onError: (err) => {
                setConfirmOpen(false);
                const f = designFailure(err, 'Не удалось удалить. Попробуйте ещё раз');
                toast.error(f.kind === 'message' ? f.text : 'Не удалось удалить');
            },
        });

    const download = async () => {
        if (!g.resultUrl) return;
        try {
            const blob = await (await fetch(g.resultUrl)).blob();
            const url = URL.createObjectURL(blob);
            const a = document.createElement('a');
            a.href = url;
            a.download = `design-${g.style.code.toLowerCase()}-${g.id.slice(0, 8)}.jpg`;
            document.body.appendChild(a);
            a.click();
            a.remove();
            URL.revokeObjectURL(url);
        } catch {
            // fetch мог не пройти из-за CORS: открываем ссылку напрямую
            window.open(g.resultUrl, '_blank', 'noopener');
        }
    };

    return (
        <div className="container">
            <PageHeader title={title} crumbs={crumbs} subtitle={`Создано ${formatDateTime(g.createdAt)}`} />
            {isError && (
                <Banner tone="warning" className={styles.offline}>Нет связи, обновляем…</Banner>
            )}
            <div className={styles.detailGrid}>
                {active && (
                    <Card>
                        <div className={cs.wait}>
                            {g.sourceUrl && (
                                // eslint-disable-next-line @next/next/no-img-element
                                <img src={g.sourceUrl} alt="Исходное фото" />
                            )}
                            <div className={cs.waitOverlay} style={g.sourceUrl ? undefined : { position: 'static', color: 'var(--text-primary)', padding: 48 }}>
                                <Spinner />
                                <span>{g.status === 'QUEUED' ? 'Ждём очереди…' : 'Рисуем новый интерьер…'}</span>
                                <span style={{ fontWeight: 400, fontSize: 13 }}>Обычно 20–60 секунд. Можно закрыть страницу — пришлём уведомление.</span>
                            </div>
                        </div>
                    </Card>
                )}

                {g.status === 'FAILED' && (
                    <>
                        <Banner tone="danger" title="Не удалось сгенерировать дизайн">
                            {designErrorText(g.errorCode)}. Попытка не списана с лимита.
                        </Banner>
                        <div className={styles.actions}>
                            {g.sourceUrl && <Button href={`/design?from=${g.id}`} icon={<RefreshCw size={16} />}>Попробовать снова</Button>}
                            <Button variant="secondary" icon={<Trash2 size={16} />} onClick={() => setConfirmOpen(true)}>Удалить</Button>
                        </div>
                    </>
                )}

                {g.status === 'DONE' && (
                    <>
                        <Card title="До и после" subtitle="Потяните ползунок, чтобы сравнить.">
                            {g.sourceUrl && g.resultUrl ? (
                                <BeforeAfterSlider beforeUrl={g.sourceUrl} afterUrl={g.resultUrl} />
                            ) : (
                                <Banner tone="warning">Изображение недоступно. Обновите страницу.</Banner>
                            )}
                            <div className={styles.actions} style={{ marginTop: 16 }}>
                                <Button href={`/design/${g.id}/estimate`} icon={<Calculator size={16} />}>Рассчитать смету</Button>
                                <Button variant="secondary" onClick={download} disabled={!g.resultUrl} icon={<Download size={16} />}>Скачать</Button>
                                <Button variant="secondary" href={`/design?from=${g.id}`} icon={<Palette size={16} />}>Другой стиль для этой комнаты</Button>
                                <Button variant="secondary" icon={<Trash2 size={16} />} onClick={() => setConfirmOpen(true)}>Удалить</Button>
                            </div>
                        </Card>

                        <Card title="Материалы отделки">
                            {g.materials.length ? <MaterialsList materials={g.materials} /> : <p className={cs.muted}>Список материалов пуст.</p>}
                        </Card>

                        {g.notInCatalog.length > 0 && (
                            <Banner tone="warning" title="Не учтено в смете">
                                Этих пожеланий нет в каталоге материалов. На картинке они могут быть, но в список и смету не попадут:
                                <ul className={styles.notInCatalog}>
                                    {g.notInCatalog.map((n, i) => <li key={i}>{n}</li>)}
                                </ul>
                            </Banner>
                        )}
                    </>
                )}

                <Card title="Параметры">
                    <DefinitionList
                        items={[
                            { term: 'Стиль', value: g.style.name },
                            { term: 'Комната', value: ROOM_TYPE_LABELS[g.roomType] ?? g.roomType },
                            { term: 'Размеры', value: `${g.room.lengthM} × ${g.room.widthM} × ${g.room.heightM} м` },
                            { term: 'Площадь пола', value: `≈ ${(g.room.lengthM * g.room.widthM).toLocaleString('ru-RU', { maximumFractionDigits: 1 })} м²` },
                            { term: 'Тариф', value: g.plan },
                            ...(g.prompt ? [{ term: 'Пожелания', value: g.prompt }] : []),
                        ]}
                    />
                </Card>
            </div>

            <ConfirmModal
                isOpen={confirmOpen}
                onClose={() => setConfirmOpen(false)}
                onConfirm={remove}
                title="Удалить генерацию?"
                message="Фото и результат будут удалены без возможности восстановления. Лимит генераций не вернётся."
                confirmLabel="Удалить"
                destructive
                isLoading={del.isPending}
            />
        </div>
    );
}
