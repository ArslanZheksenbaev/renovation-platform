'use client';

import React, { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import Link from 'next/link';
import { useParams } from 'next/navigation';
import { ArrowLeft } from 'lucide-react';
import { chatApi } from '@/api/chat.api';
import { Button } from '@/components/Button';
import { ChatComposer } from '@/components/chat/ChatComposer';
import { ChatMessageList } from '@/components/chat/ChatMessageList';
import { ROLE_LABELS, chatErrorMessage } from '@/components/chat/chatUtils';
import { Banner, PageLoader } from '@/components/ui';
import { useChatPoll, useChatSummary, useMarkChatRead, useSendChatMessage } from '@/hooks/useOrderChat';
import { useOrder } from '@/hooks/useOrders';
import { useAuthStore } from '@/store/auth';
import type { OrderMessage } from '@/types/chat.types';
import styles from './chat.module.css';

const NEAR_BOTTOM_PX = 80;

function mergeUnique(base: OrderMessage[], incoming: OrderMessage[], where: 'start' | 'end'): OrderMessage[] {
    const seen = new Set(base.map((m) => m.id));
    const fresh = incoming.filter((m) => !seen.has(m.id));
    if (!fresh.length) return base;
    return where === 'end' ? [...base, ...fresh] : [...fresh, ...base];
}

export default function OrderChatPage() {
    const params = useParams();
    const orderId = params.id as string;
    const isAuthenticated = useAuthStore((s) => s.isAuthenticated);
    const role = useAuthStore((s) => s.user?.role);

    const { data: order } = useOrder(orderId);
    const { data: summary, isLoading: summaryLoading, isError: summaryError, refetch: refetchSummary } = useChatSummary(orderId, { poll: true });
    const available = summary?.available === true;

    const [messages, setMessages] = useState<OrderMessage[]>([]);
    const [hasMoreOlder, setHasMoreOlder] = useState(false);
    const [olderLoading, setOlderLoading] = useState(false);
    const [olderError, setOlderError] = useState<string | null>(null);
    const [sendError, setSendError] = useState<string | null>(null);
    const [showNew, setShowNew] = useState(false);
    const [initialDone, setInitialDone] = useState(false);

    const scrollerRef = useRef<HTMLDivElement>(null);
    const atBottomRef = useRef(true);
    const anchorRef = useRef<number | null>(null); // scrollHeight до подгрузки старых
    const forceBottomRef = useRef(true);
    const prevLastIdRef = useRef<string | null>(null);
    const readIdRef = useRef<string | null>(null);
    const readInFlightRef = useRef(false);

    const messagesRef = useRef<OrderMessage[]>([]);
    const afterRef = useRef<string | null>(null); // курсор строится только по данным опроса
    const poll = useChatPoll(orderId, afterRef, available && isAuthenticated);
    const { refetch: refetchPoll } = poll;
    const send = useSendChatMessage(orderId);
    const markRead = useMarkChatRead(orderId);
    const { mutate: mutateRead } = markRead;

    // Данные опроса: первая загрузка (курсора нет) и новые сообщения (after)
    useEffect(() => {
        const data = poll.data;
        if (!data) return;
        const prev = messagesRef.current;
        if (prev.length === 0) setHasMoreOlder(data.hasMore);
        const next = mergeUnique(prev, data.items, 'end');
        if (next !== prev) {
            messagesRef.current = next;
            setMessages(next);
        }
        if (next.length) afterRef.current = next[next.length - 1].id;
        setInitialDone(true);
        // новых сообщений больше, чем размер страницы: забираем остаток сразу
        if (prev.length > 0 && data.hasMore && data.items.length > 0) void refetchPoll();
    }, [poll.data, refetchPoll]);

    // Прокрутка: к низу при открытии, у своих сообщений и когда пользователь внизу; иначе плашка
    useLayoutEffect(() => {
        const el = scrollerRef.current;
        if (!el) return;
        if (anchorRef.current !== null) {
            el.scrollTop += el.scrollHeight - anchorRef.current;
            anchorRef.current = null;
            return;
        }
        const last = messages.length ? messages[messages.length - 1] : null;
        const lastNow = last?.id ?? null;
        if (lastNow === prevLastIdRef.current) return;
        prevLastIdRef.current = lastNow;
        if (forceBottomRef.current || atBottomRef.current || last?.mine) {
            el.scrollTop = el.scrollHeight;
            if (lastNow) forceBottomRef.current = false;
            setShowNew(false);
        } else {
            setShowNew(true);
        }
    }, [messages]);

    // Отметка прочтения: при открытии и когда пришли новые чужие сообщения
    const lastTheirsId = useMemo(() => {
        for (let i = messages.length - 1; i >= 0; i--) if (!messages[i].mine) return messages[i].id;
        return null;
    }, [messages]);
    const unread = summary?.unreadCount ?? 0;
    const readStateRef = useRef({ ready: false, lastTheirsId: null as string | null, unread: 0 });
    useEffect(() => {
        readStateRef.current = { ready: initialDone, lastTheirsId, unread };
    }, [initialDone, lastTheirsId, unread]);
    const tryRead = useCallback(() => {
        const st = readStateRef.current;
        if (!st.ready || document.visibilityState !== 'visible' || readInFlightRef.current) return;
        if (!(st.unread > 0 || (st.lastTheirsId && st.lastTheirsId !== readIdRef.current))) return;
        readIdRef.current = st.lastTheirsId;
        readInFlightRef.current = true;
        mutateRead(undefined, { onSettled: () => { readInFlightRef.current = false; } });
    }, [mutateRead]);
    useEffect(() => {
        tryRead();
    }, [initialDone, lastTheirsId, unread, tryRead]);
    useEffect(() => {
        const onVisible = () => tryRead();
        document.addEventListener('visibilitychange', onVisible);
        return () => document.removeEventListener('visibilitychange', onVisible);
    }, [tryRead]);

    const onScroll = useCallback(() => {
        const el = scrollerRef.current;
        if (!el) return;
        const near = el.scrollHeight - el.scrollTop - el.clientHeight < NEAR_BOTTOM_PX;
        atBottomRef.current = near;
        if (near) setShowNew(false);
    }, []);

    const scrollToBottom = () => {
        const el = scrollerRef.current;
        if (el) el.scrollTo({ top: el.scrollHeight, behavior: 'smooth' });
        setShowNew(false);
    };

    const loadOlder = async () => {
        if (!messages.length || olderLoading) return;
        setOlderLoading(true);
        setOlderError(null);
        try {
            const page = await chatApi.getMessages(orderId, { before: messages[0].id });
            anchorRef.current = scrollerRef.current?.scrollHeight ?? null;
            const merged = mergeUnique(messagesRef.current, page.items, 'start');
            messagesRef.current = merged;
            setMessages(merged);
            setHasMoreOlder(page.hasMore);
        } catch (e) {
            setOlderError(chatErrorMessage(e, 'Не удалось загрузить ранние сообщения.'));
        } finally {
            setOlderLoading(false);
        }
    };

    const handleSend = async (text: string, files: File[]) => {
        setSendError(null);
        try {
            await send.mutateAsync({ text, files });
            // курсор не двигаем: забираем всё новее последнего опрошенного (чужие и своё)
            atBottomRef.current = true;
            void refetchPoll();
        } catch (e) {
            setSendError(chatErrorMessage(e));
            throw e;
        }
    };

    const backLink = (
        <Link href={`/orders/${orderId}`} className={styles.back}>
            <ArrowLeft size={16} /> К заказу
        </Link>
    );

    if (summaryLoading) return <PageLoader />;

    if (!summary && summaryError) {
        return (
            <div className={styles.page}>
                <div className={styles.head}>{backLink}</div>
                <div className={styles.unavailable}>
                    <Banner tone="danger">Не удалось загрузить переписку.</Banner>
                    <Button variant="secondary" onClick={() => void refetchSummary()}>Повторить</Button>
                </div>
            </div>
        );
    }

    if (!summary) return <PageLoader />;

    if (!available) {
        return (
            <div className={styles.page}>
                <div className={styles.head}>{backLink}</div>
                <div className={styles.unavailable}>
                    <Banner tone="info">Переписка появится, когда бригада будет назначена.</Banner>
                    <Button href={`/orders/${orderId}`} variant="secondary">Перейти к заказу</Button>
                </div>
            </div>
        );
    }

    const cp = summary.counterpart;
    const isAdmin = role === 'ADMIN';

    return (
        <div className={styles.page}>
            <div className={styles.head}>
                {backLink}
                <h1 className={styles.title}>{order?.title ?? 'Переписка по заказу'}</h1>
                {cp && <span className={styles.counterpart}>{cp.name} · {ROLE_LABELS[cp.role] ?? cp.role}</span>}
            </div>

            <div className={styles.scroller} ref={scrollerRef} onScroll={onScroll}>
                {hasMoreOlder && (
                    <Button className={styles.loadMore} size="sm" variant="secondary" isLoading={olderLoading} onClick={() => void loadOlder()}>
                        Загрузить ранее
                    </Button>
                )}
                {olderError && <Banner tone="danger">{olderError}</Banner>}

                {poll.isError && messages.length === 0 && (
                    <Banner tone="danger" action={<Button size="sm" variant="secondary" onClick={() => void poll.refetch()}>Повторить</Button>}>
                        Не удалось загрузить сообщения.
                    </Banner>
                )}
                {!initialDone && !poll.isError && <PageLoader />}
                {initialDone && messages.length === 0 && (
                    <p className={styles.empty}>
                        Сообщений пока нет. Задайте вопрос по заказу — переписка сохранится на платформе.
                    </p>
                )}
                <ChatMessageList messages={messages} />
            </div>

            <div className={styles.pillWrap}>
                {showNew && (
                    <button type="button" className={styles.newPill} onClick={scrollToBottom}>
                        Новые сообщения ↓
                    </button>
                )}
            </div>

            {summary.canWrite ? (
                <ChatComposer sending={send.isPending} error={sendError} onSend={handleSend} />
            ) : (
                <div className={styles.readonly}>
                    <Banner tone="neutral">
                        {isAdmin ? 'Режим просмотра' : 'Заказ отменён — переписка доступна только для чтения'}
                    </Banner>
                </div>
            )}
        </div>
    );
}
