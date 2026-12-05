'use client';

import React, { useEffect, useState } from 'react';
import { useParams, useRouter } from 'next/navigation';
import { CheckCircle2, Star } from 'lucide-react';
import { Button } from '@/components/Button';
import { Avatar } from '@/components/Avatar';
import { Banner, Card, Empty, PageHeader, PageLoader, Textarea } from '@/components/ui';
import { useOrder } from '@/hooks/useOrders';
import { reviewsApi } from '@/api/reviews.api';
import styles from './review.module.css';

const RATING_LABELS: Record<number, string> = {
    1: 'Очень плохо',
    2: 'Плохо',
    3: 'Нормально',
    4: 'Хорошо',
    5: 'Отлично',
};

export default function ReviewPage() {
    const params = useParams();
    const router = useRouter();
    const orderId = params.id as string;
    const { data: order, isLoading } = useOrder(orderId);

    const [rating, setRating] = useState(0);
    const [hover, setHover] = useState(0);
    const [comment, setComment] = useState('');
    const [isSubmitting, setIsSubmitting] = useState(false);
    const [error, setError] = useState<string | null>(null);
    const [state, setState] = useState<'form' | 'done' | 'exists'>('form');
    const active = hover || rating;

    useEffect(() => {
        if (!isLoading && order && order.status !== 'COMPLETED') router.replace(`/orders/${orderId}`);
    }, [order, isLoading, orderId, router]);

    const submit = async () => {
        if (!rating) return;
        setIsSubmitting(true);
        setError(null);
        try {
            await reviewsApi.create({ orderId, rating, comment: comment.trim() || undefined });
            setState('done');
        } catch (err) {
            const e = err as { response?: { data?: { code?: string; message?: string } } };
            if (e?.response?.data?.code === 'REVIEW_001') setState('exists');
            else setError(e?.response?.data?.message || 'Не удалось отправить отзыв');
        } finally {
            setIsSubmitting(false);
        }
    };

    if (isLoading || !order) return <PageLoader />;

    if (state !== 'form') {
        return (
            <div className="container container-narrow">
                <Card>
                    <Empty
                        icon={<CheckCircle2 size={26} />}
                        title={state === 'done' ? 'Спасибо за отзыв!' : 'Вы уже оставили отзыв'}
                        text={state === 'done' ? 'Ваша оценка помогает другим заказчикам выбирать надёжные бригады.' : 'По одному заказу можно оставить один отзыв.'}
                        action={<Button href={`/orders/${orderId}`}>Вернуться к заказу</Button>}
                    />
                </Card>
            </div>
        );
    }

    return (
        <div className="container container-narrow">
            <PageHeader
                crumbs={[{ label: 'Мои заказы', href: '/orders' }, { label: order.title, href: `/orders/${orderId}` }]}
                title="Отзыв о бригаде"
                subtitle="Оценка появится в профиле бригады и повлияет на её рейтинг."
            />
            <Card>
                <div className={styles.brigade}>
                    <Avatar name={order.brigadeName ?? 'Бригада'} size="lg" />
                    <div>
                        <p className={styles.name}>{order.brigadeName ?? 'Бригада'}</p>
                        <p className="text-secondary">Заказ «{order.title}»</p>
                    </div>
                </div>

                <div className={styles.rating}>
                    <div className={styles.stars} role="radiogroup" aria-label="Оценка" onMouseLeave={() => setHover(0)}>
                        {[1, 2, 3, 4, 5].map((n) => (
                            <button
                                key={n}
                                type="button"
                                role="radio"
                                aria-checked={rating === n}
                                aria-label={`${n} — ${RATING_LABELS[n]}`}
                                className={styles.star}
                                onMouseEnter={() => setHover(n)}
                                onClick={() => setRating(n)}
                            >
                                <Star size={36} className={n <= active ? styles.starOn : styles.starOff} />
                            </button>
                        ))}
                    </div>
                    <span className={styles.ratingLabel}>{active ? RATING_LABELS[active] : 'Выберите оценку'}</span>
                </div>

                <Textarea
                    label="Комментарий"
                    rows={5}
                    maxLength={2000}
                    value={comment}
                    onChange={(e) => setComment(e.target.value)}
                    placeholder="Что понравилось, что можно улучшить, соблюдались ли сроки"
                />
                {error && <Banner tone="danger">{error}</Banner>}
                <div className={styles.actions}>
                    <Button variant="secondary" onClick={() => router.back()} disabled={isSubmitting}>Отмена</Button>
                    <Button onClick={submit} disabled={!rating} isLoading={isSubmitting}>Отправить отзыв</Button>
                </div>
            </Card>
        </div>
    );
}
