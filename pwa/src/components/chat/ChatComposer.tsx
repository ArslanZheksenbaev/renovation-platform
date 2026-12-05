'use client';

import React, { useEffect, useMemo, useRef, useState } from 'react';
import { ImagePlus, Send, X } from 'lucide-react';
import { Banner } from '@/components/ui';
import { CHAT_ALLOWED_TYPES, CHAT_MAX_TEXT } from '@/types/chat.types';
import { validateChatFiles } from './chatUtils';
import styles from './chat.module.css';

interface Props {
    sending: boolean;
    /** Ошибка отправки с сервера */
    error?: string | null;
    /** Резолвится после успешной отправки; при ошибке бросает — тогда текст и файлы сохраняются */
    onSend: (text: string, files: File[]) => Promise<void>;
}

function isTouchDevice(): boolean {
    return typeof window !== 'undefined' && window.matchMedia('(pointer: coarse)').matches;
}

export function ChatComposer({ sending, error, onSend }: Props) {
    const [text, setText] = useState('');
    const [files, setFiles] = useState<File[]>([]);
    const [localError, setLocalError] = useState<string | null>(null);
    const areaRef = useRef<HTMLTextAreaElement>(null);
    const fileRef = useRef<HTMLInputElement>(null);

    const previews = useMemo(() => files.map((f) => ({ file: f, url: URL.createObjectURL(f) })), [files]);
    useEffect(() => () => previews.forEach((p) => URL.revokeObjectURL(p.url)), [previews]);

    useEffect(() => {
        const el = areaRef.current;
        if (!el) return;
        el.style.height = 'auto';
        el.style.height = `${Math.min(el.scrollHeight, 144)}px`;
    }, [text]);

    const trimmed = text.trim();
    const tooLong = trimmed.length > CHAT_MAX_TEXT;
    const canSend = !sending && !tooLong && (trimmed.length > 0 || files.length > 0);

    const submit = async () => {
        if (!canSend) return;
        setLocalError(null);
        try {
            await onSend(trimmed, files);
            setText('');
            setFiles([]);
        } catch {
            // текст и файлы остаются, ошибку показывает родитель
        }
    };

    const pickFiles = (e: React.ChangeEvent<HTMLInputElement>) => {
        const incoming = Array.from(e.target.files ?? []);
        e.target.value = '';
        if (!incoming.length) return;
        const err = validateChatFiles(files, incoming);
        if (err) {
            setLocalError(err);
            return;
        }
        setLocalError(null);
        setFiles((prev) => [...prev, ...incoming]);
    };

    const onKeyDown = (e: React.KeyboardEvent<HTMLTextAreaElement>) => {
        if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing && !isTouchDevice()) {
            e.preventDefault();
            void submit();
        }
    };

    const shownError = localError ?? error ?? (tooLong ? `Сообщение длиннее ${CHAT_MAX_TEXT} символов.` : null);

    return (
        <div className={styles.composer}>
            {shownError && <Banner tone="danger" className={styles.composerBanner}>{shownError}</Banner>}
            {previews.length > 0 && (
                <ul className={styles.previews}>
                    {previews.map((p, i) => (
                        <li key={p.url} className={styles.preview}>
                            {/* eslint-disable-next-line @next/next/no-img-element */}
                            <img src={p.url} alt={p.file.name} />
                            <button
                                type="button"
                                className={styles.previewRemove}
                                aria-label="Убрать фото"
                                disabled={sending}
                                onClick={() => setFiles((prev) => prev.filter((_, j) => j !== i))}
                            >
                                <X size={14} />
                            </button>
                        </li>
                    ))}
                </ul>
            )}
            <div className={styles.composerRow}>
                <input
                    ref={fileRef}
                    type="file"
                    hidden
                    multiple
                    accept={CHAT_ALLOWED_TYPES.join(',')}
                    onChange={pickFiles}
                />
                <button
                    type="button"
                    className={styles.iconBtn}
                    aria-label="Прикрепить фото"
                    title="Фото"
                    disabled={sending}
                    onClick={() => fileRef.current?.click()}
                >
                    <ImagePlus size={20} />
                </button>
                <textarea
                    ref={areaRef}
                    className={styles.input}
                    rows={1}
                    value={text}
                    placeholder="Сообщение"
                    aria-label="Текст сообщения"
                    onChange={(e) => setText(e.target.value)}
                    onKeyDown={onKeyDown}
                />
                <button
                    type="button"
                    className={styles.sendBtn}
                    aria-label="Отправить"
                    disabled={!canSend}
                    onClick={() => void submit()}
                >
                    <Send size={18} />
                    <span className={styles.sendLabel}>{sending ? 'Отправка…' : 'Отправить'}</span>
                </button>
            </div>
        </div>
    );
}
