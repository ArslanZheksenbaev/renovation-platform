'use client';

import React, { useRef, useState } from 'react';
import Link from 'next/link';
import { useParams, useRouter } from 'next/navigation';
import { useQueryClient } from '@tanstack/react-query';
import { ArrowLeft, CheckCircle2, Circle, CloudUpload, X } from 'lucide-react';
import { Button } from '@/components/Button';
import { Banner, Card, Empty, PageHeader, PageLoader, Progress, cx } from '@/components/ui';
import { milestoneKeys, useMilestone } from '@/hooks/useMilestones';
import { milestonesApi } from '@/api/milestones.api';
import { useAuthStore } from '@/store/auth';
import { formatDateShort, formatPrice } from '@/utils/format';
import type { MilestoneCriterion } from '@/types/order.types';
import styles from '../submit.module.css';

const MAX_MEDIA = 10;
const GENERAL = 'general';

type Shot = { file: File; preview: string };

/**
 * Сдача этапа (ТЗ-2). К каждому критерию с «нужно фото» нужно хотя бы одно фото, иначе сдать этап нельзя.
 * Сервер сохраняет EXIF-дату и SHA-256 каждого фото; старые фото помечаются для заказчика.
 */
export default function SubmitMilestonePage() {
    const params = useParams();
    const router = useRouter();
    const queryClient = useQueryClient();
    const { user } = useAuthStore();
    const orderId = params.id as string;
    const milestoneId = params.milestoneId as string;

    const [shots, setShots] = useState<Record<string, Shot[]>>({});
    const [target, setTarget] = useState<string>(GENERAL);
    const [dragOver, setDragOver] = useState<string | null>(null);
    const [uploadProgress, setUploadProgress] = useState(0);
    const [isUploading, setIsUploading] = useState(false);
    const [isDone, setIsDone] = useState(false);
    const [error, setError] = useState('');
    const fileInputRef = useRef<HTMLInputElement>(null);

    const { data: milestone, isLoading } = useMilestone(orderId, milestoneId);

    if (isLoading) return <PageLoader />;
    if (!milestone) {
        return <div className="container"><Banner tone="danger">Этап не найден.</Banner></div>;
    }

    const media = milestone.media ?? [];
    const criteria = (milestone.criteria ?? []).filter((c) => c.state === 'ACTIVE');
    // Критерии, принятые до доработки, остаются принятыми — фото нужны только для остальных
    const photoCriteria = criteria.filter((c) => c.photoRequired && c.result !== 'MET');
    const notMet = criteria.filter((c) => c.result === 'NOT_MET');
    const newCount = Object.values(shots).reduce((n, list) => n + list.length, 0);
    const freeSlots = MAX_MEDIA - media.length - newCount;
    const existingFor = (c: MilestoneCriterion) => media.filter((m) => m.criterionId === c.id && m.uploadedBy === user?.id).length;
    const missing = photoCriteria.filter((c) => existingFor(c) + (shots[c.id]?.length ?? 0) === 0);
    const nothingAtAll = media.length + newCount === 0;
    const rework = milestone.status === 'REWORK';

    const openPicker = (key: string) => {
        setTarget(key);
        fileInputRef.current?.click();
    };

    const addPhotos = (key: string, files: FileList | File[] | null) => {
        if (!files) return;
        const images = Array.from(files).filter((f) => f.type.startsWith('image/'));
        if (!images.length) {
            setError('Можно загружать только фотографии (JPEG, PNG, WebP)');
            return;
        }
        if (images.length > freeSlots) {
            setError(`Можно добавить ещё ${Math.max(0, freeSlots)} фото (всего не больше ${MAX_MEDIA})`);
            return;
        }
        if (images.some((f) => f.size > 20 * 1024 * 1024)) {
            setError('Фото больше 20 МБ не принимаются');
            return;
        }
        setError('');
        setShots((prev) => ({
            ...prev,
            [key]: [...(prev[key] ?? []), ...images.map((f) => ({ file: f, preview: URL.createObjectURL(f) }))],
        }));
        if (fileInputRef.current) fileInputRef.current.value = '';
    };

    const removePhoto = (key: string, index: number) => {
        setShots((prev) => {
            const list = prev[key] ?? [];
            URL.revokeObjectURL(list[index].preview);
            return { ...prev, [key]: list.filter((_, i) => i !== index) };
        });
    };

    const handleSubmit = async () => {
        if (missing.length > 0) {
            setError(`Критерий «${missing[0].text}» требует фото`);
            return;
        }
        if (nothingAtAll) {
            setError('Добавьте хотя бы одно фото выполненных работ');
            return;
        }
        setIsUploading(true);
        setError('');
        try {
            const groups = Object.entries(shots).filter(([, list]) => list.length > 0);
            let done = 0;
            for (const [key, list] of groups) {
                // бэкенд принимает не больше 5 файлов за запрос
                for (let i = 0; i < list.length; i += 5) {
                    await milestonesApi.uploadMedia(orderId, milestoneId, list.slice(i, i + 5).map((s) => s.file), key === GENERAL ? undefined : key);
                }
                done += 1;
                setUploadProgress(Math.round((done / Math.max(1, groups.length)) * 80));
            }
            await milestonesApi.submit(orderId, milestoneId);
            setUploadProgress(100);
            queryClient.invalidateQueries({ queryKey: milestoneKeys.detail(orderId, milestoneId) });
            setIsDone(true);
        } catch (err: unknown) {
            const e = err as { response?: { data?: { code?: string; message?: string } } };
            setError(e?.response?.data?.code === 'CONTRACT_012'
                ? 'Сдать этап можно только после подписания договора обеими сторонами.'
                : e?.response?.data?.message || 'Не удалось отправить этап. Попробуйте ещё раз.');
        } finally {
            setIsUploading(false);
        }
    };

    if (isDone) {
        return (
            <div className="container container-narrow">
                <Card>
                    <Empty
                        icon={<CheckCircle2 size={26} />}
                        title="Этап отправлен на проверку"
                        text="Заказчик проверит каждый критерий приёмки. Если он не ответит за 48 часов, этап будет принят автоматически."
                        action={<Button href={`/orders/${orderId}/milestones/${milestoneId}`}>Открыть этап</Button>}
                    />
                </Card>
            </div>
        );
    }

    const dropZone = (key: string, title: string, required: boolean, existing: number, hint?: string) => {
        const list = shots[key] ?? [];
        const ok = !required || existing + list.length > 0;
        return (
            <Card key={key} compact>
                <div className={styles.groupHead}>
                    <span className={styles.groupTitle}>
                        {required ? (ok ? <CheckCircle2 size={18} className={styles.ok} /> : <Circle size={18} className={styles.req} />) : null}
                        {title}
                    </span>
                    <span className="text-secondary">
                        {required ? 'Нужно фото' : 'Необязательно'}{existing > 0 ? ` · уже загружено: ${existing}` : ''}
                    </span>
                </div>
                {hint && <p className={styles.reworkHint}>{hint}</p>}
                <div className={styles.grid}>
                    {list.map((s, i) => (
                        <div key={s.preview} className={styles.thumb}>
                            {/* eslint-disable-next-line @next/next/no-img-element */}
                            <img src={s.preview} alt={`Фото ${i + 1}`} />
                            <button type="button" className={styles.remove} onClick={() => removePhoto(key, i)} aria-label="Удалить фото">
                                <X size={14} />
                            </button>
                        </div>
                    ))}
                    {freeSlots > 0 && (
                        <button
                            type="button"
                            className={cx(styles.drop, dragOver === key && styles.dropActive)}
                            onClick={() => openPicker(key)}
                            onDragOver={(e) => { e.preventDefault(); setDragOver(key); }}
                            onDragLeave={() => setDragOver(null)}
                            onDrop={(e) => { e.preventDefault(); setDragOver(null); addPhotos(key, e.dataTransfer.files); }}
                        >
                            <CloudUpload size={28} />
                            <span className={styles.dropTitle}>Перетащите фото или выберите файлы</span>
                            <span className="text-secondary">JPEG, PNG, WebP до 20 МБ</span>
                        </button>
                    )}
                </div>
            </Card>
        );
    };

    return (
        <div className="container">
            <Link href={`/orders/${orderId}/milestones/${milestoneId}`} className={styles.back}>
                <ArrowLeft size={16} /> {milestone.title}
            </Link>
            <PageHeader
                title={rework ? 'Повторная сдача этапа' : 'Сдача этапа'}
                subtitle="Приложите фотоотчёт: по каждому критерию с отметкой «нужно фото» и общие фото работ."
            />

            {rework && notMet.length > 0 && (
                <Banner tone="warning" title="Заказчик отметил как невыполненное">
                    {notMet.map((c) => `«${c.text}»${c.comment ? ` — ${c.comment}` : ''}`).join('; ')}
                    {milestone.reworkDueAt && `. Срок доработки: ${formatDateShort(milestone.reworkDueAt)}.`}
                </Banner>
            )}

            <input
                ref={fileInputRef}
                type="file"
                accept="image/*"
                capture="environment"
                multiple
                hidden
                onChange={(e) => addPhotos(target, e.target.files)}
            />

            <div className={styles.layout}>
                <div className={styles.column}>
                    {photoCriteria.map((c) => dropZone(c.id, c.text, true, existingFor(c), c.result === 'NOT_MET' ? c.comment : undefined))}
                    {dropZone(
                        GENERAL,
                        photoCriteria.length > 0 ? 'Общие фото работ' : 'Фотоотчёт',
                        photoCriteria.length === 0 && media.length === 0,
                        media.filter((m) => !m.criterionId).length,
                    )}
                    <p className="text-secondary">
                        Снимайте на объекте. Фото без даты съёмки или старше суток будут помечены для заказчика.
                        Всего до {MAX_MEDIA} фото на этап.
                    </p>
                </div>

                <aside className={styles.aside}>
                    <Card title={milestone.title}>
                        <div className={styles.row}>
                            <span className="text-secondary">Сумма этапа</span>
                            <span className={styles.amount}>{formatPrice(milestone.amount)}</span>
                        </div>
                        {criteria.length > 0 && (
                            <div className={styles.checklist}>
                                <span className={styles.label}>Критерии приёмки</span>
                                {criteria.map((c) => {
                                    const done = c.result === 'MET' || !c.photoRequired || existingFor(c) + (shots[c.id]?.length ?? 0) > 0;
                                    return (
                                        <span key={c.id} className={cx(styles.check, done && styles.checkDone)}>
                                            {done ? <CheckCircle2 size={16} /> : <Circle size={16} />} {c.text}
                                        </span>
                                    );
                                })}
                            </div>
                        )}
                        {isUploading && <Progress label="Загружаем фото…" value={uploadProgress} color="primary" />}
                        {error && <Banner tone="danger">{error}</Banner>}
                        <Button
                            fullWidth
                            size="lg"
                            onClick={handleSubmit}
                            isLoading={isUploading}
                            loadingText="Отправляем…"
                            disabled={missing.length > 0 || nothingAtAll}
                        >
                            Отправить на проверку
                        </Button>
                        <Button fullWidth variant="ghost" onClick={() => router.back()} disabled={isUploading}>Отмена</Button>
                        <p className={styles.note}>
                            После отправки у заказчика 48 часов на проверку. Если он не ответит, этап будет принят автоматически.
                        </p>
                    </Card>
                </aside>
            </div>
        </div>
    );
}
