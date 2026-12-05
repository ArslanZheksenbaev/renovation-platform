'use client';

import React, { useState } from 'react';
import { useParams } from 'next/navigation';
import { useRouter } from 'next/navigation';
import { BadgeCheck, MapPin, MessageSquare, Plus, Star } from 'lucide-react';
import { Button } from '@/components/Button';
import { Avatar } from '@/components/Avatar';
import { Modal } from '@/components/Modal';
import { Badge, Banner, Card, Empty, PageHeader, PageLoader, cx, layout } from '@/components/ui';
import { useBrigade, useBrigadeReviews } from '@/hooks/useBrigades';
import { useAssignBrigade, useOrders } from '@/hooks/useOrders';
import { useAuthStore } from '@/store/auth';
import { formatDateShort, formatPrice, plural } from '@/utils/format';
import { SPECIALIZATION_LABELS } from '@/types/brigade.types';
import styles from '../brigades.module.css';

function Stars({ value, size = 14 }: { value: number; size?: number }) {
    return (
        <span aria-label={`${value} из 5`}>
            {[1, 2, 3, 4, 5].map((n) => (
                <Star key={n} size={size} className={styles.star} style={n > Math.round(value) ? { fill: 'none', color: 'var(--border)' } : undefined} />
            ))}
        </span>
    );
}

export default function BrigadeProfilePage() {
    const params = useParams();
    const router = useRouter();
    const brigadeId = params.id as string;
    const { user, isAuthenticated } = useAuthStore();
    const isCustomer = user?.role === 'CUSTOMER';

    const { data: brigade, isLoading, isError } = useBrigade(brigadeId);
    const [reviewsSize, setReviewsSize] = useState(10);
    const { data: reviewsPage } = useBrigadeReviews(brigadeId, 0, reviewsSize);
    const { data: drafts } = useOrders(isCustomer ? { status: 'DRAFT', size: 50 } : {});
    const assign = useAssignBrigade();

    const [lightbox, setLightbox] = useState<string | null>(null);
    const [offerOpen, setOfferOpen] = useState(false);
    const [selectedDraft, setSelectedDraft] = useState('');
    const [error, setError] = useState('');

    if (isLoading) return <PageLoader />;
    if (isError || !brigade) {
        return <div className="container"><Banner tone="danger">Бригада не найдена.</Banner></div>;
    }

    const name = brigade.user.fullName || 'Бригада';
    const reviews = reviewsPage?.items ?? [];
    const draftOrders = isCustomer ? (drafts?.items ?? []).filter((o) => o.status === 'DRAFT') : [];

    const offer = async () => {
        if (!selectedDraft) return;
        setError('');
        try {
            await assign.mutateAsync({ orderId: selectedDraft, brigadeUserId: brigade.userId });
            router.push(`/orders/${selectedDraft}`);
        } catch (err) {
            const e = err as { response?: { data?: { message?: string } } };
            setError(e?.response?.data?.message || 'Не удалось предложить заказ.');
        }
    };

    return (
        <div className="container">
            <PageHeader crumbs={[{ label: 'Каталог бригад', href: '/brigades' }, { label: name }]} title="" />

            <div className={layout.sidebar}>
                <div className={layout.stackLg}>
                    <Card>
                        <div className={styles.hero}>
                            <Avatar name={name} src={brigade.user.avatarUrl} size="xl" />
                            <div className={styles.heroText}>
                                <h1 className={styles.name}>
                                    {name}
                                    {brigade.isVerified && <BadgeCheck size={22} className={styles.verified} aria-label="Верифицирована" />}
                                </h1>
                                <div className={styles.stats}>
                                    <span><Star size={14} className={styles.star} /> <b>{brigade.rating ? brigade.rating.toFixed(1).replace('.', ',') : '—'}</b> · {plural(reviewsPage?.total ?? 0, 'отзыв', 'отзыва', 'отзывов')}</span>
                                    {brigade.user.city && <span><MapPin size={14} /> {brigade.user.city}</span>}
                                    {brigade.experienceYears != null && <span>Опыт: <b>{brigade.experienceYears} лет</b></span>}
                                    <span>Выполнено заказов: <b>{brigade.totalOrders}</b></span>
                                </div>
                                <div className={styles.tags}>
                                    {brigade.isVerified ? <Badge tone="success" icon={<BadgeCheck size={14} />}>Верифицирована</Badge> : <Badge tone="warning">Не верифицирована</Badge>}
                                    {brigade.specializations.map((s) => <Badge key={s}>{SPECIALIZATION_LABELS[s]}</Badge>)}
                                </div>
                            </div>
                        </div>
                    </Card>

                    <Card title="О бригаде">
                        <p className={styles.about}>{brigade.description || 'Бригада ещё не заполнила описание.'}</p>
                    </Card>

                    <Card title={`Портфолио (${brigade.portfolioUrls.length})`}>
                        {brigade.portfolioUrls.length === 0 ? (
                            <p className="text-secondary">Фото работ пока нет.</p>
                        ) : (
                            <div className={styles.gallery}>
                                {brigade.portfolioUrls.map((url, i) => (
                                    <button key={url + i} type="button" className={styles.galleryItem} onClick={() => setLightbox(url)}>
                                        {/* eslint-disable-next-line @next/next/no-img-element */}
                                        <img src={url} alt={`Работа ${i + 1}`} loading="lazy" />
                                    </button>
                                ))}
                            </div>
                        )}
                    </Card>

                    <Card title="Отзывы заказчиков">
                        {reviews.length === 0 ? (
                            <Empty icon={<MessageSquare size={24} />} title="Отзывов пока нет" text="Отзыв оставляет заказчик после завершения заказа." />
                        ) : (
                            <>
                                <div className={styles.ratingSummary}>
                                    <span className={styles.ratingBig}>{brigade.rating.toFixed(1).replace('.', ',')}</span>
                                    <div>
                                        <Stars value={brigade.rating} size={18} />
                                        <p className="text-secondary">{plural(reviewsPage?.total ?? reviews.length, 'отзыв', 'отзыва', 'отзывов')}</p>
                                    </div>
                                </div>
                                <ul className={styles.reviews}>
                                    {reviews.map((r) => (
                                        <li key={r.id} className={styles.review}>
                                            <div className={styles.reviewHead}>
                                                <b>{r.reviewer.fullName}</b>
                                                <span className="text-muted tabular">{formatDateShort(r.createdAt)}</span>
                                            </div>
                                            <Stars value={r.rating} />
                                            {r.comment && <p>{r.comment}</p>}
                                        </li>
                                    ))}
                                </ul>
                                {reviewsPage && reviewsPage.total > reviews.length && (
                                    <Button variant="secondary" onClick={() => setReviewsSize((s) => s + 10)}>Показать ещё</Button>
                                )}
                            </>
                        )}
                    </Card>
                </div>

                <aside className={layout.sticky}>
                    <Card title="Работа с бригадой">
                        {!isAuthenticated ? (
                            <>
                                <p className="text-secondary">Войдите как заказчик, чтобы предложить этой бригаде заказ.</p>
                                <Button href={`/login?from=/brigades/${brigadeId}`} fullWidth>Войти</Button>
                            </>
                        ) : isCustomer ? (
                            <>
                                <p className="text-secondary">Бригада получит заказ и сможет принять его, отказаться или предложить свою разбивку сумм по этапам.</p>
                                <Button fullWidth onClick={() => setOfferOpen(true)} disabled={draftOrders.length === 0}>Предложить заказ</Button>
                                <Button
                                    fullWidth
                                    variant="secondary"
                                    icon={<Plus size={16} />}
                                    href={`/orders/new?brigade=${brigade.userId}&brigadeName=${encodeURIComponent(name)}`}
                                >
                                    Создать заказ для бригады
                                </Button>
                                {draftOrders.length === 0 && <p className="text-muted" style={{ fontSize: 12 }}>У вас нет черновиков — создайте новый заказ.</p>}
                            </>
                        ) : (
                            <p className="text-secondary">Предлагать заказы могут заказчики.</p>
                        )}
                    </Card>
                </aside>
            </div>

            <Modal isOpen={offerOpen} onClose={() => setOfferOpen(false)} title="Предложить заказ">
                <p className="text-secondary">Выберите черновик — он будет отправлен бригаде «{name}».</p>
                <ul className={styles.drafts}>
                    {draftOrders.map((o) => (
                        <li key={o.id}>
                            <button type="button" className={cx(styles.draft, selectedDraft === o.id && styles.draftOn)} onClick={() => setSelectedDraft(o.id)}>
                                <span><b>{o.title}</b><br /><span className="text-secondary">{o.city}</span></span>
                                <span className="tabular">{formatPrice(o.totalAmount)}</span>
                            </button>
                        </li>
                    ))}
                </ul>
                {error && <Banner tone="danger">{error}</Banner>}
                <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
                    <Button variant="secondary" onClick={() => setOfferOpen(false)}>Отмена</Button>
                    <Button onClick={offer} disabled={!selectedDraft} isLoading={assign.isPending}>Назначить бригаду</Button>
                </div>
            </Modal>

            <Modal isOpen={!!lightbox} onClose={() => setLightbox(null)} title="Портфолио" size="lg">
                {/* eslint-disable-next-line @next/next/no-img-element */}
                {lightbox && <img src={lightbox} alt="Работа бригады" className={styles.lightbox} />}
            </Modal>
        </div>
    );
}
