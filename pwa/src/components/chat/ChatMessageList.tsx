'use client';

import React from 'react';
import type { OrderMessage } from '@/types/chat.types';
import { dayKey, dayLabel, messageTime } from './chatUtils';
import styles from './chat.module.css';

function MessageBubble({ message }: { message: OrderMessage }) {
    const photos = message.attachments ?? [];
    return (
        <div className={`${styles.row} ${message.mine ? styles.rowMine : ''}`}>
            <div className={`${styles.bubble} ${message.mine ? styles.bubbleMine : styles.bubbleTheirs}`}>
                {!message.mine && <span className={styles.sender}>{message.senderName}</span>}
                {photos.length > 0 && (
                    <div className={`${styles.photos} ${photos.length === 1 ? styles.photosOne : ''}`}>
                        {photos.map((a) => (
                            <a key={a.id} href={a.url} target="_blank" rel="noopener noreferrer" className={styles.photo}>
                                {/* presigned-ссылка MinIO: next/image не подходит */}
                                {/* eslint-disable-next-line @next/next/no-img-element */}
                                <img src={a.url} alt="Фото из переписки" loading="lazy" />
                            </a>
                        ))}
                    </div>
                )}
                {message.text && <p className={styles.text}>{message.text}</p>}
                <span className={styles.time}>{messageTime(message.createdAt)}</span>
            </div>
        </div>
    );
}

/** Лента сообщений с разделителями по дням. Текст выводится только как текст. */
export function ChatMessageList({ messages }: { messages: OrderMessage[] }) {
    const nodes: React.ReactNode[] = [];
    let prevDay = '';
    for (const m of messages) {
        const key = dayKey(m.createdAt);
        if (key !== prevDay) {
            nodes.push(
                <div key={`day-${key}`} className={styles.day}>
                    <span>{dayLabel(m.createdAt)}</span>
                </div>,
            );
            prevDay = key;
        }
        nodes.push(<MessageBubble key={m.id} message={m} />);
    }
    return <>{nodes}</>;
}
