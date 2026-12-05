'use client';

import React, { Suspense, useMemo, useState } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { Search, UserPlus, Users } from 'lucide-react';
import { Button } from '@/components/Button';
import { BrigadeCard } from '@/components/BrigadeCard';
import { OrderCardSkeleton } from '@/components/Skeleton';
import { Banner, Card, Checkbox, Empty, PageHeader, Select, cx } from '@/components/ui';
import { useBrigades } from '@/hooks/useBrigades';
import { useAssignBrigade, useOrder } from '@/hooks/useOrders';
import { useAuthStore } from '@/store/auth';
import { SPECIALIZATION_LABELS, type Specialization } from '@/types/brigade.types';
import styles from './brigades.module.css';

const CITIES = ['Алматы', 'Астана', 'Шымкент', 'Караганда', 'Актобе', 'Тараз', 'Павлодар', 'Усть-Каменогорск', 'Семей', 'Атырау', 'Костанай', 'Кызылорда'];

function CatalogContent() {
    const router = useRouter();
    const params = useSearchParams();
    const assignOrderId = params.get('assign');
    const { user } = useAuthStore();
    const isCustomer = user?.role === 'CUSTOMER';

    const [city, setCity] = useState('');
    const [query, setQuery] = useState('');
    const [specs, setSpecs] = useState<Specialization[]>([]);
    const [minRating, setMinRating] = useState(0);
    const [minExperience, setMinExperience] = useState(0);
    const [verifiedOnly, setVerifiedOnly] = useState(false);
    const [sort, setSort] = useState<'rating' | 'experience' | 'orders'>('rating');

    const { data, isLoading, isError } = useBrigades({ city: city || undefined, size: 60 });
    const { data: assignOrder } = useOrder(assignOrderId);
    const assign = useAssignBrigade();
    const [assignError, setAssignError] = useState('');

    const brigades = useMemo(() => (data?.items ?? [])
        .filter((b) => !query || b.user.fullName.toLowerCase().includes(query.toLowerCase()) || b.description?.toLowerCase().includes(query.toLowerCase()))
        .filter((b) => specs.length === 0 || specs.every((s) => b.specializations.includes(s)))
        .filter((b) => b.rating >= minRating)
        .filter((b) => (b.experienceYears ?? 0) >= minExperience)
        .filter((b) => !verifiedOnly || b.isVerified)
        .sort((a, b) => sort === 'rating' ? b.rating - a.rating : sort === 'experience' ? (b.experienceYears ?? 0) - (a.experienceYears ?? 0) : b.totalOrders - a.totalOrders),
    [data, query, specs, minRating, minExperience, verifiedOnly, sort]);

    const doAssign = async (brigadeUserId: string) => {
        if (!assignOrderId) return;
        setAssignError('');
        try {
            await assign.mutateAsync({ orderId: assignOrderId, brigadeUserId });
            router.push(`/orders/${assignOrderId}`);
        } catch (err) {
            const e = err as { response?: { data?: { message?: string } } };
            setAssignError(e?.response?.data?.message || 'Не удалось назначить бригаду.');
        }
    };

    const resetFilters = () => { setCity(''); setQuery(''); setSpecs([]); setMinRating(0); setMinExperience(0); setVerifiedOnly(false); };

    return (
        <div className="container">
            <PageHeader
                title="Каталог бригад"
                subtitle="Проверенные строительные бригады Казахстана с рейтингом, портфолио и историей заказов."
            />
            {assignOrderId && (
                <Banner tone="info" title="Выбор бригады для заказа">
                    {assignOrder ? `«${assignOrder.title}» — нажмите «Назначить» у подходящей бригады.` : 'Нажмите «Назначить» у подходящей бригады.'}
                </Banner>
            )}
            {assignError && <Banner tone="danger">{assignError}</Banner>}

            <div className={styles.layout}>
                <aside className={styles.filters}>
                    <Card compact>
                        <Select label="Город" value={city} onChange={(e) => setCity(e.target.value)}>
                            <option value="">Все города</option>
                            {CITIES.map((c) => <option key={c} value={c}>{c}</option>)}
                        </Select>
                        <div className={styles.filterGroup}>
                            <span className={styles.filterLabel}>Специализации</span>
                            {(Object.keys(SPECIALIZATION_LABELS) as Specialization[]).map((s) => (
                                <Checkbox
                                    key={s}
                                    label={SPECIALIZATION_LABELS[s]}
                                    checked={specs.includes(s)}
                                    onChange={() => setSpecs((cur) => cur.includes(s) ? cur.filter((x) => x !== s) : [...cur, s])}
                                />
                            ))}
                        </div>
                        <Select label="Рейтинг от" value={minRating} onChange={(e) => setMinRating(Number(e.target.value))}>
                            <option value={0}>Любой</option>
                            <option value={4}>4,0 и выше</option>
                            <option value={4.5}>4,5 и выше</option>
                        </Select>
                        <Select label="Опыт от" value={minExperience} onChange={(e) => setMinExperience(Number(e.target.value))}>
                            <option value={0}>Любой</option>
                            <option value={3}>3 лет</option>
                            <option value={5}>5 лет</option>
                            <option value={10}>10 лет</option>
                        </Select>
                        <Checkbox label="Только верифицированные" checked={verifiedOnly} onChange={(e) => setVerifiedOnly(e.target.checked)} />
                        <Button variant="ghost" size="sm" onClick={resetFilters}>Сбросить фильтры</Button>
                    </Card>
                </aside>

                <section className={styles.results}>
                    <div className={styles.toolbar}>
                        <label className={styles.search}>
                            <Search size={16} />
                            <input type="search" placeholder="Название бригады или вид работ" value={query} onChange={(e) => setQuery(e.target.value)} />
                        </label>
                        <select className={styles.sort} value={sort} onChange={(e) => setSort(e.target.value as typeof sort)} aria-label="Сортировка">
                            <option value="rating">По рейтингу</option>
                            <option value="experience">По опыту</option>
                            <option value="orders">По числу заказов</option>
                        </select>
                    </div>

                    {isLoading ? (
                        <div className={styles.grid}>{[0, 1, 2, 3].map((i) => <OrderCardSkeleton key={i} />)}</div>
                    ) : isError ? (
                        <Banner tone="danger">Не удалось загрузить каталог.</Banner>
                    ) : brigades.length === 0 ? (
                        <Card>
                            <Empty icon={<Users size={26} />} title="Ничего не нашли" text="Измените фильтры или город." action={<Button variant="secondary" onClick={resetFilters}>Сбросить фильтры</Button>} />
                        </Card>
                    ) : (
                        <>
                            <p className="text-secondary">Найдено: {brigades.length}</p>
                            <div className={cx(styles.grid)}>
                                {brigades.map((b) => (
                                    <BrigadeCard
                                        key={b.id}
                                        brigade={b}
                                        action={
                                            <>
                                                <Button size="sm" variant="secondary" href={`/brigades/${b.id}`}>Подробнее</Button>
                                                {isCustomer && assignOrderId && (
                                                    <Button size="sm" onClick={() => doAssign(b.userId)} isLoading={assign.isPending && assign.variables?.brigadeUserId === b.userId} icon={<UserPlus size={14} />}>
                                                        Назначить
                                                    </Button>
                                                )}
                                            </>
                                        }
                                    />
                                ))}
                            </div>
                        </>
                    )}
                </section>
            </div>
        </div>
    );
}

export default function BrigadesCatalogPage() {
    return (
        <Suspense>
            <CatalogContent />
        </Suspense>
    );
}
