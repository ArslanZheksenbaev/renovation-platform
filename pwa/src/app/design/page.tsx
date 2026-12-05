'use client';

import React, { Suspense, useMemo, useRef, useState } from 'react';
import Link from 'next/link';
import { useRouter, useSearchParams } from 'next/navigation';
import { Sparkles } from 'lucide-react';
import { Button } from '@/components/Button';
import { Banner, Card, Empty, PageHeader, PageLoader, StatusPill, Textarea } from '@/components/ui';
import { useToast } from '@/components/Toast';
import { PhotoPicker } from '@/components/design/PhotoPicker';
import { RoomTypeChips } from '@/components/design/RoomTypeChips';
import { StylePicker } from '@/components/design/StylePicker';
import { DimensionsFields, parseMeters, validateDimensions, type DimensionsValue } from '@/components/design/DimensionsFields';
import { QuotaBadge } from '@/components/design/QuotaBadge';
import { PlansModal } from '@/components/design/PlansModal';
import { designFailure } from '@/components/design/designErrors';
import { useCreateDesign, useDesignGeneration, useDesignHistory, useDesignQuota, useDesignStyles } from '@/hooks/useDesign';
import { useAuthStore } from '@/store/auth';
import { formatDateShort } from '@/utils/format';
import { DESIGN_LIMITS, ROOM_TYPE_LABELS, type DesignRoomType } from '@/types/design.types';
import styles from './design.module.css';
import cs from '@/components/design/design.module.css';


function HistoryThumb({ url, alt }: { url: string | null; alt: string }) {
    const [broken, setBroken] = useState(false);
    if (!url || broken) return <span className={cs.placeholder} style={{ fontSize: 13 }}>{alt}</span>;
    // eslint-disable-next-line @next/next/no-img-element
    return <img src={url} alt={alt} loading="lazy" onError={() => setBroken(true)} />;
}

function History() {
    const { data, isLoading, isError, hasNextPage, fetchNextPage, isFetchingNextPage } = useDesignHistory();
    const items = data?.pages.flatMap((p) => p.items ?? []) ?? [];
    return (
        <Card title="История генераций">
            {isLoading ? <PageLoader /> : isError ? (
                <Banner tone="danger">Не удалось загрузить историю.</Banner>
            ) : items.length === 0 ? (
                <Empty icon={<Sparkles size={26} />} title="Пока пусто" text="Здесь появятся ваши дизайны." />
            ) : (
                <>
                    <div className={cs.histGrid}>
                        {items.map((g) => (
                            <Link key={g.id} href={`/design/${g.id}`} className={cs.histItem}>
                                <span className={cs.histThumb}>
                                    <HistoryThumb url={g.thumbnailUrl} alt={g.styleName} />
                                    <span className={cs.histBadge}>
                                        <StatusPill kind="design" status={g.status} size="sm" />
                                    </span>
                                </span>
                                <span className={cs.histBody}>
                                    <strong>{g.styleName}</strong>
                                    <span className={cs.muted}>{ROOM_TYPE_LABELS[g.roomType] ?? g.roomType} · {formatDateShort(g.createdAt)}</span>
                                </span>
                            </Link>
                        ))}
                    </div>
                    {hasNextPage && (
                        <div className={styles.more}>
                            <Button variant="secondary" isLoading={isFetchingNextPage} onClick={() => fetchNextPage()}>Показать ещё</Button>
                        </div>
                    )}
                </>
            )}
        </Card>
    );
}

function DesignForm() {
    const router = useRouter();
    const toast = useToast();
    const params = useSearchParams();
    const from = params.get('from');
    const { data: styleList, isLoading: stylesLoading, isError: stylesError } = useDesignStyles();
    const { data: quota } = useDesignQuota();
    const { data: source } = useDesignGeneration(from);
    const create = useCreateDesign();

    const [file, setFile] = useState<File | null>(null);
    const [photoError, setPhotoError] = useState<string | null>(null);
    const [dimsError, setDimsError] = useState<string | null>(null);
    const [promptError, setPromptError] = useState<string | null>(null);
    // Один ключ на неизменную форму: повтор после сетевой ошибки не спишет квоту дважды
    const idem = useRef<{ sig: string; key: string } | null>(null);
    const [roomType, setRoomType] = useState<DesignRoomType | null>(null);
    const [styleCode, setStyleCode] = useState<string | null>(null);
    const [dims, setDims] = useState<DimensionsValue>({ length: '', width: '', height: '2.7' });
    const [prompt, setPrompt] = useState('');
    const [submitted, setSubmitted] = useState(false);
    const [formError, setFormError] = useState<string | null>(null);
    const [plansOpen, setPlansOpen] = useState(false);
    const [prefilledFor, setPrefilledFor] = useState<string | null>(null);

    // ?from=: подставляем параметры прошлой генерации один раз
    if (source && prefilledFor !== source.id) {
        setPrefilledFor(source.id);
        setRoomType(source.roomType);
        setDims({ length: String(source.room.lengthM), width: String(source.room.widthM), height: String(source.room.heightM) });
    }

    const existingUrl = !file && from ? source?.sourceUrl ?? null : null;
    const canReuse = !!from && !!source?.sourceUrl && !file;
    const errors = useMemo(() => validateDimensions(dims), [dims]);
    const dimsInvalid = Object.values(errors).some(Boolean);
    const exhausted = !!quota && quota.remaining <= 0;

    const submit = (e: React.FormEvent) => {
        e.preventDefault();
        setSubmitted(true);
        setFormError(null);
        setDimsError(null);
        setPromptError(null);
        if (!file && !canReuse) return setPhotoError('Загрузите фото комнаты');
        if (!roomType) return setFormError('Выберите тип комнаты');
        if (!styleCode) return setFormError('Выберите стиль');
        if (dimsInvalid) return setFormError('Проверьте размеры комнаты');
        const sig = JSON.stringify([file && [file.name, file.size, file.lastModified], file ? null : from, roomType, styleCode, dims, prompt.trim()]);
        if (idem.current?.sig !== sig) idem.current = { sig, key: crypto.randomUUID() };
        create.mutate(
            {
                idempotencyKey: idem.current.key,
                photo: file,
                sourceGenerationId: file ? null : from,
                roomType,
                styleCode,
                lengthM: parseMeters(dims.length),
                widthM: parseMeters(dims.width),
                heightM: parseMeters(dims.height),
                prompt,
            },
            {
                onSuccess: (g) => router.push(`/design/${g.id}`),
                onError: (err) => {
                    const f = designFailure(err, 'Не удалось запустить генерацию. Попробуйте ещё раз');
                    if (f.kind === 'paywall') setPlansOpen(true);
                    else if (f.field === 'photo') setPhotoError(f.text);
                    else if (f.field === 'dimensions') setDimsError(f.text);
                    else if (f.field === 'prompt') setPromptError(f.text);
                    else toast.error(f.text);
                },
            },
        );
    };

    return (
        <form className={styles.form} onSubmit={submit} noValidate>
            <QuotaBadge onPlans={() => setPlansOpen(true)} />

            <Card title="1. Фото комнаты" subtitle="Снимайте комнату целиком, при хорошем свете.">
                <PhotoPicker file={file} onFile={setFile} existingUrl={existingUrl} error={photoError} onError={setPhotoError} />
            </Card>

            <Card title="2. Тип комнаты">
                <RoomTypeChips value={roomType} onChange={setRoomType} />
                {submitted && !roomType && <p role="alert" style={{ color: 'var(--danger)', fontSize: 13 }}>Выберите тип комнаты</p>}
            </Card>

            <Card title="3. Стиль">
                {stylesLoading ? <PageLoader /> : stylesError || !styleList ? (
                    <Banner tone="danger">Не удалось загрузить стили. Обновите страницу.</Banner>
                ) : (
                    <StylePicker styles={styleList} value={styleCode} onChange={setStyleCode} />
                )}
                {submitted && !styleCode && <p role="alert" style={{ color: 'var(--danger)', fontSize: 13 }}>Выберите стиль</p>}
            </Card>

            <Card title="4. Размеры комнаты">
                <DimensionsFields value={dims} onChange={setDims} errors={submitted ? errors : undefined} />
                {dimsError && <p role="alert" style={{ color: 'var(--danger)', fontSize: 13 }}>{dimsError}</p>}
            </Card>

            <Card title="5. Пожелания" subtitle="Необязательно. Материалы отделки учтём в списке, остальное отразим на картинке.">
                <Textarea
                    rows={3}
                    maxLength={DESIGN_LIMITS.maxPrompt}
                    placeholder="Например: тёмный пол, больше растений, зелёный диван"
                    value={prompt}
                    onChange={(e) => setPrompt(e.target.value)}
                    aria-label="Пожелания"
                />
                {promptError && <p role="alert" style={{ color: 'var(--danger)', fontSize: 13 }}>{promptError}</p>}
                <div className={styles.counter}>{prompt.length}/{DESIGN_LIMITS.maxPrompt}</div>
            </Card>

            <div className={styles.submit}>
                {formError && <Banner tone="danger">{formError}</Banner>}
                {exhausted && <Banner tone="warning" action={<Button size="sm" onClick={() => setPlansOpen(true)}>Тарифы</Button>}>Лимит генераций исчерпан.</Banner>}
                <Button type="submit" size="lg" fullWidth isLoading={create.isPending} loadingText="Отправляем…" icon={<Sparkles size={18} />}>
                    Сгенерировать
                </Button>
            </div>

            <PlansModal isOpen={plansOpen} onClose={() => setPlansOpen(false)} exhausted={exhausted} />
        </form>
    );
}

export default function DesignPage() {
    const user = useAuthStore((s) => s.user);
    if (user && user.role !== 'CUSTOMER') {
        return (
            <div className="container">
                <PageHeader title="Дизайн интерьера" />
                <Banner tone="info">Генерация дизайна доступна заказчикам.</Banner>
            </div>
        );
    }
    return (
        <div className="container">
            <PageHeader title="Дизайн интерьера" subtitle="Загрузите фото комнаты и посмотрите её в новом стиле. Обычно это занимает 20–60 секунд." />
            <div style={{ display: 'flex', flexDirection: 'column', gap: 'var(--space-xl)' }}>
                <Suspense fallback={<PageLoader />}>
                    <DesignForm />
                </Suspense>
                <History />
            </div>
        </div>
    );
}
