'use client';

import React, { useEffect, useState } from 'react';
import { useRouter } from 'next/navigation';
import { useQueryClient } from '@tanstack/react-query';
import { ImagePlus, X } from 'lucide-react';
import { Button } from '@/components/Button';
import { BrigadeCard } from '@/components/BrigadeCard';
import { Banner, Card, Input, PageHeader, PageLoader, Textarea, cx, layout } from '@/components/ui';
import { useAuthStore } from '@/store/auth';
import { brigadeKeys, useMyBrigade } from '@/hooks/useBrigades';
import { brigadesApi } from '@/api/brigades.api';
import { SPECIALIZATION_LABELS, type BrigadeProfile, type Specialization } from '@/types/brigade.types';
import styles from '../profile.module.css';

/** Анкета бригады: описание, опыт, специализации, портфолио. Заказчик редактирует данные на странице профиля. */
export default function BrigadeProfileEditPage() {
    const router = useRouter();
    const queryClient = useQueryClient();
    const { user } = useAuthStore();
    const isBrigade = user?.role === 'BRIGADE';
    const { data: brigade, isLoading, isError } = useMyBrigade(isBrigade);

    const [description, setDescription] = useState('');
    const [experience, setExperience] = useState('');
    const [specs, setSpecs] = useState<Specialization[]>([]);
    const [portfolio, setPortfolio] = useState<string[]>([]);
    const [newUrl, setNewUrl] = useState('');
    const [saving, setSaving] = useState(false);
    const [message, setMessage] = useState<{ tone: 'success' | 'danger'; text: string } | null>(null);

    useEffect(() => {
        if (user && !isBrigade) router.replace('/profile');
    }, [user, isBrigade, router]);

    useEffect(() => {
        if (!brigade) return;
        setDescription(brigade.description ?? '');
        setExperience(brigade.experienceYears != null ? String(brigade.experienceYears) : '');
        setSpecs(brigade.specializations ?? []);
        setPortfolio(brigade.portfolioUrls ?? []);
    }, [brigade]);

    if (!user || !isBrigade || isLoading) return <PageLoader />;

    const toggleSpec = (s: Specialization) => setSpecs((cur) => (cur.includes(s) ? cur.filter((x) => x !== s) : [...cur, s]));

    const addUrl = () => {
        const url = newUrl.trim();
        if (!/^https?:\/\/\S+$/i.test(url)) {
            setMessage({ tone: 'danger', text: 'Укажите ссылку на фото, начинающуюся с http:// или https://' });
            return;
        }
        setPortfolio((p) => [...p, url]);
        setNewUrl('');
        setMessage(null);
    };

    const save = async (e: React.FormEvent) => {
        e.preventDefault();
        const years = experience ? parseInt(experience, 10) : undefined;
        if (years != null && (Number.isNaN(years) || years < 0 || years > 70)) {
            setMessage({ tone: 'danger', text: 'Опыт — число лет от 0 до 70.' });
            return;
        }
        setSaving(true);
        setMessage(null);
        try {
            await brigadesApi.updateMyProfile({ description: description.trim(), experienceYears: years, specializations: specs, portfolioUrls: portfolio });
            queryClient.invalidateQueries({ queryKey: brigadeKeys.all });
            setMessage({ tone: 'success', text: 'Анкета сохранена.' });
        } catch (err) {
            const e2 = err as { response?: { data?: { message?: string } } };
            setMessage({ tone: 'danger', text: e2?.response?.data?.message || 'Не удалось сохранить анкету.' });
        } finally {
            setSaving(false);
        }
    };

    const preview: BrigadeProfile | null = brigade
        ? { ...brigade, description, experienceYears: experience ? parseInt(experience, 10) : undefined, specializations: specs }
        : null;

    return (
        <div className="container">
            <PageHeader
                crumbs={[{ label: 'Профиль', href: '/profile' }, { label: 'Анкета бригады' }]}
                title="Мой профиль бригады"
                subtitle="Анкета видна заказчикам в каталоге. Чем подробнее — тем чаще вас выбирают."
            />
            {isError && <Banner tone="danger">Не удалось загрузить анкету. Обновите страницу.</Banner>}
            {brigade && !brigade.isVerified && (brigade.verificationDocsCount > 0 ? (
                <Banner tone="info" action={<Button size="sm" variant="secondary" href="/profile/verify/documents">Документы</Button>}>
                    Документы на проверке у администратора. После верификации анкета появится в каталоге.
                </Banner>
            ) : (
                <Banner tone="warning" action={<Button size="sm" href="/profile/verify/documents">Загрузить документы</Button>}>
                    Аккаунт не верифицирован. Загрузите документы, чтобы появляться в каталоге и получать заказы.
                </Banner>
            ))}
            {message && <Banner tone={message.tone}>{message.text}</Banner>}

            <div className={layout.sidebar}>
                <form className={layout.stackLg} onSubmit={save}>
                    <Card title="О бригаде">
                        <Textarea
                            label="Описание"
                            rows={5}
                            maxLength={2000}
                            value={description}
                            onChange={(e) => setDescription(e.target.value)}
                            placeholder="Состав бригады, какие работы выполняете, гарантии, инструмент…"
                            hint={`${description.length} / 2000`}
                        />
                        <Input label="Опыт работы, лет" type="number" min={0} max={70} value={experience} onChange={(e) => setExperience(e.target.value)} />
                    </Card>

                    <Card title="Специализации" subtitle="По ним заказчики фильтруют каталог.">
                        <div className={styles.chips}>
                            {(Object.keys(SPECIALIZATION_LABELS) as Specialization[]).map((s) => (
                                <button key={s} type="button" className={cx(styles.chip, specs.includes(s) && styles.chipOn)} onClick={() => toggleSpec(s)} aria-pressed={specs.includes(s)}>
                                    {SPECIALIZATION_LABELS[s]}
                                </button>
                            ))}
                        </div>
                    </Card>

                    <Card title={`Портфолио (${portfolio.length})`} subtitle="Ссылки на фото выполненных работ.">
                        {portfolio.length > 0 && (
                            <div className={styles.portfolio}>
                                {portfolio.map((url, i) => (
                                    <div key={url + i} className={styles.portfolioItem}>
                                        {/* eslint-disable-next-line @next/next/no-img-element */}
                                        <img src={url} alt={`Работа ${i + 1}`} loading="lazy" />
                                        <button type="button" className={styles.remove} onClick={() => setPortfolio((p) => p.filter((_, j) => j !== i))} aria-label="Удалить фото">
                                            <X size={14} />
                                        </button>
                                    </div>
                                ))}
                            </div>
                        )}
                        <div className={styles.row}>
                            <Input label="Ссылка на фото" value={newUrl} onChange={(e) => setNewUrl(e.target.value)} placeholder="https://…" />
                            <Button variant="secondary" onClick={addUrl} icon={<ImagePlus size={16} />}>Добавить</Button>
                        </div>
                    </Card>

                    <div>
                        <Button type="submit" size="lg" isLoading={saving} loadingText="Сохраняем…">Сохранить анкету</Button>
                    </div>
                </form>

                <aside className={layout.sticky}>
                    <Card title="Как вас видят заказчики" compact>
                        {preview ? <BrigadeCard brigade={preview} /> : <p className="text-secondary">Предпросмотр появится после загрузки анкеты.</p>}
                    </Card>
                </aside>
            </div>
        </div>
    );
}
