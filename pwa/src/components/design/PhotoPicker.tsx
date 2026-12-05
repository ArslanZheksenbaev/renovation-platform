'use client';

import React, { useEffect, useMemo, useRef, useState } from 'react';
import { ImagePlus } from 'lucide-react';
import { Button } from '@/components/Button';
import { cx } from '@/components/ui';
import { formatFileSize } from '@/utils/format';
import { DESIGN_LIMITS } from '@/types/design.types';
import styles from './design.module.css';

interface Props {
    file: File | null;
    onFile: (f: File | null) => void;
    /** Исходник существующей генерации (?from=) — показывается, пока не выбран новый файл */
    existingUrl?: string | null;
    error?: string | null;
    onError: (msg: string | null) => void;
}

export function PhotoPicker({ file, onFile, existingUrl, error, onError }: Props) {
    const inputRef = useRef<HTMLInputElement>(null);
    const [dragging, setDragging] = useState(false);
    const objectUrl = useMemo(() => (file ? URL.createObjectURL(file) : null), [file]);

    useEffect(() => {
        if (!objectUrl) return;
        return () => URL.revokeObjectURL(objectUrl);
    }, [objectUrl]);

    const accept = (f: File | undefined) => {
        if (!f) return;
        if (!(DESIGN_LIMITS.photoTypes as readonly string[]).includes(f.type)) {
            onError('Подойдёт фото в формате JPG, PNG или WebP');
            return;
        }
        if (f.size > DESIGN_LIMITS.maxPhotoBytes) {
            onError(`Файл ${formatFileSize(f.size)} — максимум 15 МБ`);
            return;
        }
        onError(null);
        onFile(f);
    };

    const shown = objectUrl ?? existingUrl ?? null;

    return (
        <div>
            <input
                ref={inputRef}
                type="file"
                accept="image/jpeg,image/png,image/webp"
                className={styles.hiddenInput}
                onChange={(e) => {
                    accept(e.target.files?.[0]);
                    e.target.value = '';
                }}
            />
            {shown ? (
                <div className="stack" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                    <div className={styles.preview}>
                        {/* eslint-disable-next-line @next/next/no-img-element */}
                        <img src={shown} alt="Фото комнаты" />
                    </div>
                    <div className={styles.previewActions}>
                        <Button variant="secondary" size="sm" onClick={() => inputRef.current?.click()}>
                            {file || !existingUrl ? 'Заменить фото' : 'Загрузить другое'}
                        </Button>
                        {file && <span className={styles.muted}>{file.name} · {formatFileSize(file.size)}</span>}
                        {!file && existingUrl && <span className={styles.muted}>Фото из прошлой генерации</span>}
                    </div>
                </div>
            ) : (
                <div
                    className={cx(styles.drop, dragging && styles.dropActive)}
                    role="button"
                    tabIndex={0}
                    onClick={() => inputRef.current?.click()}
                    onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                            e.preventDefault();
                            inputRef.current?.click();
                        }
                    }}
                    onDragOver={(e) => {
                        e.preventDefault();
                        setDragging(true);
                    }}
                    onDragLeave={() => setDragging(false)}
                    onDrop={(e) => {
                        e.preventDefault();
                        setDragging(false);
                        accept(e.dataTransfer.files?.[0]);
                    }}
                >
                    <ImagePlus size={32} />
                    <strong>Загрузите фото комнаты</strong>
                    <span>Перетащите файл сюда или нажмите, чтобы выбрать. На телефоне можно сделать снимок.</span>
                    <span className={styles.muted}>JPG, PNG или WebP, до 15 МБ, короткая сторона от 512 px</span>
                </div>
            )}
            {error && <p role="alert" style={{ color: 'var(--danger)', fontSize: 13, marginTop: 6 }}>{error}</p>}
        </div>
    );
}
