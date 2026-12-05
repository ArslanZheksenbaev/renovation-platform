'use client';

import React, { useState } from 'react';
import Link from 'next/link';
import { ClipboardList, RefreshCw } from 'lucide-react';
import { Button } from '@/components/Button';
import { isNotVerifiedError, NotVerifiedBanner } from '@/components/NotVerifiedBanner';
import { SpecializationPicker } from '@/components/SpecializationPicker';
import { Badge, Banner, Checkbox, Empty, PageHeader, PageLoader, Select, StatusPill } from '@/components/ui';
import { useFeed } from '@/hooks/useResponses';
import { useSplitPolicy } from '@/hooks/useSplitProposals';
import { useAuthStore } from '@/store/auth';
import { SPECIALIZATION_LABELS, type Specialization } from '@/types/brigade.types';
import type { OrderFeedListItem } from '@/types/order.types';
import { CITIES } from '@/utils/cities';
import { formatDate, formatPrice, plural } from '@/utils/format';
import styles from './feed.module.css';

function FeedCard({ item }: { item: OrderFeedListItem }) {
    const responded = item.myResponseStatus === 'PENDING' || item.myResponseStatus === 'SELECTED';
    const rejected = item.myResponseStatus === 'REJECTED';
    return (
        <article className={styles.card}>
            <div className={styles.cardTop}>
                <div>
                    <Link href={`/feed/${item.id}`} className={styles.cardTitle}>{item.title}</Link>
                    <p className={styles.meta}>
                        {item.city} · {plural(item.milestonesCount, 'этап', 'этапа', 'этапов')} · заказчик {item.customerFirstName}
                    </p>
                </div>
                <span className={styles.amount}>{formatPrice(item.totalAmount)}</span>
            </div>
            <div className={styles.tags}>
                {item.specializations.map((s) => <Badge key={s} size="sm">{SPECIALIZATION_LABELS[s] ?? s}</Badge>)}
            </div>
            <div className={styles.tags}>
                <span className={styles.meta}>
                    Опубликован {formatDate(item.publishedAt)} · до {formatDate(item.publicationExpiresAt)} · откликов: {item.responsesCount}
                </span>
                {responded && <StatusPill kind="response" status={item.myResponseStatus} size="sm" />}
                {responded && <Badge tone="success" size="sm">Вы откликнулись</Badge>}
                {rejected && <Badge tone="danger" size="sm">Отклик отклонён</Badge>}
                {!item.responsesOpen && !responded && !rejected && <Badge tone="muted" size="sm">Набор откликов закрыт</Badge>}
                <Button size="sm" variant={responded ? 'secondary' : 'primary'} href={`/feed/${item.id}`}>
                    {responded ? 'Мой отклик' : 'Открыть'}
                </Button>
            </div>
        </article>
    );
}

export default function FeedPage() {
    const role = useAuthStore((s) => s.user?.role);
    const { data: policy } = useSplitPolicy();
    const [city, setCity] = useState('');
    const [specs, setSpecs] = useState<Specialization[]>([]);
    const [anySpec, setAnySpec] = useState(false);
    const [sort, setSort] = useState<'new' | 'amount'>('new');
    const [page, setPage] = useState(0);

    const enabled = policy?.responsesEnabled !== false && (role === undefined || role === 'BRIGADE');
    const { data, isLoading, isError, error, refetch } = useFeed({
        ...(city ? { city } : {}),
        ...(!anySpec && specs.length ? { specializations: specs } : {}),
        anySpecialization: anySpec,
        sort,
        page,
        size: 20,
    }, enabled);

    if (role && role !== 'BRIGADE') {
        return <div className="container"><Banner tone="neutral">Лента заказов доступна бригадам.</Banner></div>;
    }
    if (policy?.responsesEnabled === false) {
        return <div className="container"><Empty title="Лента заказов отключена" text="Заказы сейчас назначаются только из каталога." /></div>;
    }

    const notVerified = isError && isNotVerifiedError(error);
    const items = data?.items ?? [];
    const totalPages = data ? Math.ceil(data.total / (data.size || 20)) : 0;

    return (
        <div className="container">
            <PageHeader
                title="Лента заказов"
                subtitle="Опубликованные заказы вашего города. Откликнитесь с согласием на разбивку заказчика или предложите свою."
                actions={<Button variant="secondary" href="/responses">Мои отклики</Button>}
            />

            {notVerified ? (
                <NotVerifiedBanner />
            ) : (
                <>
                    <section className={styles.filters}>
                        <div className={styles.filterRow}>
                            <Select label="Город" value={city} onChange={(e) => { setCity(e.target.value); setPage(0); }}>
                                <option value="">Мой город</option>
                                {CITIES.map((c) => <option key={c} value={c}>{c}</option>)}
                            </Select>
                            <Select label="Сортировка" value={sort} onChange={(e) => { setSort(e.target.value as 'new' | 'amount'); setPage(0); }}>
                                <option value="new">Сначала новые</option>
                                <option value="amount">По сумме (убыв.)</option>
                            </Select>
                            <Checkbox
                                label="Все специализации"
                                checked={anySpec}
                                onChange={(e) => { setAnySpec(e.target.checked); setPage(0); }}
                            />
                        </div>
                        {!anySpec && (
                            <>
                                <SpecializationPicker value={specs} onChange={(v) => { setSpecs(v); setPage(0); }} />
                                {specs.length === 0 && <span className={styles.meta}>Не выбрано — показываем заказы по специализациям вашей анкеты.</span>}
                            </>
                        )}
                    </section>

                    {isLoading ? (
                        <PageLoader />
                    ) : isError ? (
                        <Banner
                            tone="danger"
                            title="Не удалось загрузить ленту"
                            action={<Button size="sm" variant="secondary" onClick={() => refetch()} icon={<RefreshCw size={14} />}>Повторить</Button>}
                        >
                            Проверьте соединение и попробуйте ещё раз.
                        </Banner>
                    ) : items.length === 0 ? (
                        <Empty
                            icon={<ClipboardList size={26} />}
                            title="Подходящих заказов пока нет"
                            text="Измените город или специализации либо включите «Все специализации». Новые заказы приходят уведомлением."
                        />
                    ) : (
                        <section className={styles.list}>
                            {items.map((item) => <FeedCard key={item.id} item={item} />)}
                            {totalPages > 1 && (
                                <div className={styles.pager}>
                                    <Button variant="secondary" size="sm" disabled={page === 0} onClick={() => setPage(page - 1)}>Назад</Button>
                                    <span className={styles.meta}>{page + 1} из {totalPages}</span>
                                    <Button variant="secondary" size="sm" disabled={page + 1 >= totalPages} onClick={() => setPage(page + 1)}>Далее</Button>
                                </div>
                            )}
                        </section>
                    )}
                </>
            )}
        </div>
    );
}
