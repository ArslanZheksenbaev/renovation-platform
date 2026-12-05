'use client';

import React, { useEffect, useRef, useState } from 'react';
import { useRouter } from 'next/navigation';
import { useQueryClient } from '@tanstack/react-query';
import { BadgeCheck, Clock, CloudUpload, FileText, ShieldAlert, Trash2 } from 'lucide-react';
import { Button } from '@/components/Button';
import { Banner, Card, PageHeader, PageLoader, cx, layout } from '@/components/ui';
import { track } from '@/lib/analytics/analytics';
import { useAuthStore } from '@/store/auth';
import { brigadeKeys, useMyBrigade } from '@/hooks/useBrigades';
import { brigadesApi } from '@/api/brigades.api';
import { formatDateShort, formatFileSize } from '@/utils/format';
import styles from './documents.module.css';

interface FileItem {
    id: string;
    file: File;
    previewUrl: string;
    isPdf: boolean;
}

const MAX_BYTES = 20 * 1024 * 1024;

/** Верификация бригады: загрузка документов, проверка администратором */
export default function DocumentVerificationPage() {
    const router = useRouter();
    const queryClient = useQueryClient();
    const { user } = useAuthStore();
    const isBrigade = user?.role === 'BRIGADE';
    const { data: brigade, isLoading } = useMyBrigade(isBrigade);
    const [files, setFiles] = useState<FileItem[]>([]);
    const [uploading, setUploading] = useState(false);
    const [drag, setDrag] = useState(false);
    const [error, setError] = useState<string | null>(null);
    const [success, setSuccess] = useState(false);
    const inputRef = useRef<HTMLInputElement>(null);

    useEffect(() => {
        if (user && !isBrigade) router.replace('/profile');
    }, [user, isBrigade, router]);

    if (!user || !isBrigade || isLoading) return <PageLoader />;

    const verified = !!brigade?.isVerified;
    const docsCount = brigade?.verificationDocsCount ?? 0;
    const status: 'verified' | 'review' | 'none' = verified ? 'verified' : docsCount > 0 ? 'review' : 'none';

    const addFiles = (list: FileList | null) => {
        if (!list) return;
        setError(null);
        const next: FileItem[] = [];
        for (const file of Array.from(list)) {
            const isImage = file.type.startsWith('image/');
            const isPdf = file.type === 'application/pdf';
            if (!isImage && !isPdf) { setError('Поддерживаются JPEG, PNG, WebP и PDF'); continue; }
            if (file.size > MAX_BYTES) { setError(`Файл «${file.name}» больше 20 МБ`); continue; }
            next.push({ id: crypto.randomUUID(), file, previewUrl: isImage ? URL.createObjectURL(file) : '', isPdf });
        }
        setFiles((f) => [...f, ...next]);
        if (inputRef.current) inputRef.current.value = '';
    };

    const remove = (id: string) => setFiles((f) => {
        const item = f.find((x) => x.id === id);
        if (item?.previewUrl) URL.revokeObjectURL(item.previewUrl);
        return f.filter((x) => x.id !== id);
    });

    const upload = async () => {
        if (!files.length) return;
        setUploading(true);
        setError(null);
        try {
            await brigadesApi.uploadDocs(files.map((f) => f.file));
            track({ name: 'brigade_verify_request' });
            files.forEach((f) => f.previewUrl && URL.revokeObjectURL(f.previewUrl));
            setFiles([]);
            setSuccess(true);
            queryClient.invalidateQueries({ queryKey: brigadeKeys.all });
        } catch (err) {
            const e = err as { response?: { data?: { message?: string } } };
            setError(e?.response?.data?.message || 'Не удалось загрузить документы.');
        } finally {
            setUploading(false);
        }
    };

    return (
        <div className="container">
            <PageHeader
                crumbs={[{ label: 'Профиль', href: '/profile' }, { label: 'Верификация' }]}
                title="Верификация бригады"
                subtitle="Документы проверяет администратор. Верифицированные бригады показываются в каталоге с галочкой и чаще получают заказы."
            />

            {status === 'verified' && (
                <Banner tone="success" icon={<BadgeCheck size={18} />} title="Аккаунт верифицирован">
                    {brigade?.verifiedAt ? `Проверка пройдена ${formatDateShort(brigade.verifiedAt)}.` : 'Проверка пройдена.'} Документы можно дополнить при необходимости.
                </Banner>
            )}
            {status === 'review' && (
                <Banner tone="warning" icon={<Clock size={18} />} title="Документы на проверке">
                    Загружено документов: {docsCount}. Вы можете продолжать пользоваться приложением во время проверки.
                </Banner>
            )}
            {status === 'none' && (
                <Banner tone="neutral" icon={<ShieldAlert size={18} />} title="Аккаунт не верифицирован">
                    Загрузите документы, чтобы появляться в каталоге и получать заказы.
                </Banner>
            )}
            {success && <Banner tone="success">Документы отправлены на проверку.</Banner>}
            {error && <Banner tone="danger">{error}</Banner>}

            <div className={layout.sidebar}>
                <Card title="Загрузка документов">
                    <button
                        type="button"
                        className={cx(styles.drop, drag && styles.dropActive)}
                        onClick={() => inputRef.current?.click()}
                        onDragOver={(e) => { e.preventDefault(); setDrag(true); }}
                        onDragLeave={() => setDrag(false)}
                        onDrop={(e) => { e.preventDefault(); setDrag(false); addFiles(e.dataTransfer.files); }}
                    >
                        <CloudUpload size={32} />
                        <span className={styles.dropTitle}>Перетащите файлы сюда или нажмите для выбора</span>
                        <span className="text-secondary">JPEG, PNG, WebP, PDF до 20 МБ</span>
                    </button>
                    <input ref={inputRef} type="file" multiple accept="image/jpeg,image/png,image/webp,application/pdf" hidden onChange={(e) => addFiles(e.target.files)} />

                    {files.length > 0 && (
                        <ul className={styles.files}>
                            {files.map((f) => (
                                <li key={f.id} className={styles.file}>
                                    {f.isPdf ? (
                                        <span className={styles.pdf}><FileText size={20} /></span>
                                    ) : (
                                        // eslint-disable-next-line @next/next/no-img-element
                                        <img src={f.previewUrl} alt="" className={styles.thumb} />
                                    )}
                                    <span className={styles.fileName}>{f.file.name}</span>
                                    <span className="text-muted tabular">{formatFileSize(f.file.size)}</span>
                                    <button type="button" className={styles.remove} onClick={() => remove(f.id)} aria-label="Удалить файл"><Trash2 size={16} /></button>
                                </li>
                            ))}
                        </ul>
                    )}
                    <div>
                        <Button onClick={upload} disabled={!files.length} isLoading={uploading} loadingText="Загружаем…">
                            Отправить на проверку{files.length ? ` (${files.length})` : ''}
                        </Button>
                    </div>
                </Card>

                <Card as="aside" title="Какие документы нужны" compact>
                    <ul className={styles.list}>
                        <li>Удостоверение личности руководителя бригады</li>
                        <li>Свидетельство ИП или справка о регистрации ТОО</li>
                        <li>Сертификаты и допуски (электрика, газ, высотные работы) — если есть</li>
                    </ul>
                    <p className="text-secondary" style={{ fontSize: 13 }}>
                        Документы видят только администраторы платформы. Они не публикуются в каталоге.
                    </p>
                </Card>
            </div>
        </div>
    );
}
