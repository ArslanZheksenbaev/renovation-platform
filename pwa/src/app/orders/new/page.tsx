'use client';

import React, { Suspense, useEffect, useState } from 'react';
import Link from 'next/link';
import { useRouter, useSearchParams } from 'next/navigation';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useQueryClient } from '@tanstack/react-query';
import { ArrowDown, ArrowUp, BadgeCheck, Check, CheckCircle2, Megaphone, Plus, Star, Trash2, Wand2 } from 'lucide-react';
import { track } from '@/lib/analytics/analytics';
import { amountBucket } from '@/lib/analytics/events';
import { Button } from '@/components/Button';
import { Avatar } from '@/components/Avatar';
import { CriteriaEditor, cleanCriteria, hasCriteria } from '@/components/CriteriaEditor';
import { SplitShareBar } from '@/components/SplitProposal';
import { Banner, Card, Empty, Input, PageHeader, PageLoader, Select, Stepper, Textarea, cx } from '@/components/ui';
import { useOrderDraftStore, TYPICAL_SPLIT } from '@/store/order-draft.store';
import { useBrigades } from '@/hooks/useBrigades';
import { useToast } from '@/components/Toast';
import { SpecializationPicker } from '@/components/SpecializationPicker';
import { useSplitPolicy } from '@/hooks/useSplitProposals';
import { orderKeys } from '@/hooks/useOrders';
import { ordersApi } from '@/api/orders.api';
import { formatDateShort, formatPrice } from '@/utils/format';
import { apiErrorMessage, checkSplit, sharePercent } from '@/utils/splitPolicy';
import { createOrderSchema, type CreateOrderFormData } from '@/utils/validation';
import { SPECIALIZATION_LABELS } from '@/types/brigade.types';
import { CITIES } from '@/utils/cities';
import styles from './new-order.module.css';

const STEPS = ['Основное', 'Этапы и критерии', 'Бригада', 'Проверка'];

// ─── Step 1 ─────────────────────────────────────────────────────────────────
function StepDetails() {
    const { setDetails, nextStep, title, description, address, city, totalAmount, specializations, setSpecializations } = useOrderDraftStore();
    const { data: policy } = useSplitPolicy();
    const { register, handleSubmit, formState: { errors } } = useForm<CreateOrderFormData>({
        resolver: zodResolver(createOrderSchema),
        defaultValues: { title, description, address, city: city || 'Алматы', totalAmount: totalAmount || undefined },
    });

    return (
        <form className={styles.form} onSubmit={handleSubmit((d) => { setDetails(d); nextStep(); })}>
            <Card title="Что нужно сделать" subtitle="Чем точнее описание, тем меньше вопросов у бригады и споров при приёмке.">
                <Input label="Название работ" required placeholder="Ремонт 2-комнатной квартиры, ЖК Нурлы Тау" error={errors.title?.message} {...register('title')} />
                <Textarea label="Описание" rows={4} placeholder="Объём работ, материалы, особые требования…" error={errors.description?.message} {...register('description')} />
                <div className={styles.grid2}>
                    <Select label="Город" required error={errors.city?.message} {...register('city')}>
                        {CITIES.map((c) => <option key={c} value={c}>{c}</option>)}
                    </Select>
                    <Input label="Адрес объекта" required placeholder="пр. Аль-Фараби 77/8, кв. 54" error={errors.address?.message} {...register('address')} />
                </div>
                <Input
                    label="Общая сумма, ₸"
                    required
                    type="number"
                    inputMode="numeric"
                    placeholder="1 250 000"
                    error={errors.totalAmount?.message}
                    hint="Сумма делится на этапы на следующем шаге. Оплата идёт напрямую бригаде после приёмки каждого этапа."
                    {...register('totalAmount', { valueAsNumber: true })}
                />
            </Card>
            {policy?.responsesEnabled !== false && (
                <Card title="Специализации" subtitle="Выберите от 1 до 3 видов работ. По ним бригады находят заказ в ленте откликов.">
                    <SpecializationPicker value={specializations} onChange={setSpecializations} max={3} />
                </Card>
            )}
            <div className={styles.footer}>
                <span />
                <Button type="submit">Далее: этапы</Button>
            </div>
        </form>
    );
}

// ─── Step 2 ─────────────────────────────────────────────────────────────────
function StepMilestones() {
    const { milestones, totalAmount, updateMilestone, addMilestone, removeMilestone, moveMilestone, applySplit, nextStep, prevStep, milestonesOnly, editingOrderId } = useOrderDraftStore();
    const router = useRouter();
    const queryClient = useQueryClient();
    const toast = useToast();
    const [saving, setSaving] = useState(false);
    const [saveError, setSaveError] = useState('');
    const { data: policy } = useSplitPolicy();
    const [percentMode, setPercentMode] = useState(false);
    const [open, setOpen] = useState<number | null>(0);

    useEffect(() => {
        if (milestones.length === 0) addMilestone();
    }, [milestones.length, addMilestone]);

    const assigned = milestones.reduce((s, m) => s + (m.amount || 0), 0);
    const balanced = assigned === totalAmount;
    const missingTitle = milestones.findIndex((m) => !m.title.trim());
    const missingCriteria = milestones.map((m, i) => (hasCriteria(m.criteria) ? null : m.title || `Этап ${i + 1}`)).filter(Boolean) as string[];
    const splitError = balanced ? checkSplit(milestones, totalAmount, policy) : null;
    const canNext = milestones.length > 0 && balanced && !splitError && missingTitle < 0 && missingCriteria.length === 0;

    const saveMilestones = async () => {
        setSaving(true);
        setSaveError('');
        try {
            await ordersApi.createMilestones(editingOrderId, milestones.map((m, i) => ({
                title: m.title.trim(),
                description: m.description || undefined,
                amount: m.amount,
                percentOfTotal: totalAmount ? Math.round(sharePercent(m.amount, totalAmount) * 100) / 100 : undefined,
                sortOrder: i,
                dueDate: m.dueDate || undefined,
                criteria: cleanCriteria(m.criteria),
            })));
            queryClient.invalidateQueries({ queryKey: orderKeys.all });
            queryClient.invalidateQueries({ queryKey: ['responses'] });
            useOrderDraftStore.getState().reset();
            toast.success('Этапы обновлены — бригады с откликами получат уведомление');
            router.push(`/orders/${editingOrderId}`);
        } catch (err) {
            setSaveError(apiErrorMessage(err, 'Не удалось сохранить этапы. Попробуйте ещё раз.'));
        } finally {
            setSaving(false);
        }
    };

    return (
        <div className={styles.form}>
            {milestonesOnly && (
                <Banner tone="warning">Отклики, отправленные на прежние этапы, станут устаревшими, пока бригады их не обновят.</Banner>
            )}
            <Card
                title={`Этапы (${milestones.length})`}
                subtitle="Каждый этап принимается и оплачивается отдельно. Задайте сумму, срок и критерии приёмки."
                actions={
                    <div className={styles.toolbar}>
                        <div className={styles.toggle} role="group" aria-label="Режим ввода суммы">
                            <button type="button" className={cx(!percentMode && styles.toggleOn)} onClick={() => setPercentMode(false)}>₸</button>
                            <button type="button" className={cx(percentMode && styles.toggleOn)} onClick={() => setPercentMode(true)}>%</button>
                        </div>
                        <Button size="sm" variant="secondary" icon={<Wand2 size={14} />} onClick={() => { applySplit(TYPICAL_SPLIT.percents, TYPICAL_SPLIT.titles); setOpen(0); }}>
                            Типовая разбивка
                        </Button>
                    </div>
                }
            >
                <SplitShareBar amounts={milestones.map((m) => m.amount || 0)} total={totalAmount} />

                <ol className={styles.milestones}>
                    {milestones.map((m, i) => {
                        const share = sharePercent(m.amount || 0, totalAmount);
                        const expanded = open === i;
                        return (
                            <li key={i} className={cx(styles.milestone, expanded && styles.milestoneOpen)}>
                                <button type="button" className={styles.milestoneHead} onClick={() => setOpen(expanded ? null : i)} aria-expanded={expanded}>
                                    <span className={styles.num}>{i + 1}</span>
                                    <span className={styles.mTitle}>{m.title || 'Новый этап'}</span>
                                    {!hasCriteria(m.criteria) && <span className={styles.warnTag}>нет критериев</span>}
                                    <span className={styles.mAmount}>{m.amount ? formatPrice(m.amount) : '—'}</span>
                                    <span className={styles.mShare}>{share ? `${share.toLocaleString('ru-RU', { maximumFractionDigits: 1 })}%` : ''}</span>
                                </button>
                                {expanded && (
                                    <div className={styles.milestoneBody}>
                                        <Input label="Название этапа" required value={m.title} onChange={(e) => updateMilestone(i, { title: e.target.value })} placeholder="Электромонтаж" />
                                        <Textarea label="Что входит в этап" rows={2} value={m.description} onChange={(e) => updateMilestone(i, { description: e.target.value })} />
                                        <div className={styles.grid3}>
                                            {percentMode ? (
                                                <Input
                                                    label="Доля от общей суммы, %"
                                                    type="number"
                                                    min={0}
                                                    max={100}
                                                    step={0.5}
                                                    value={m.estimatedPercent || ''}
                                                    onChange={(e) => {
                                                        const p = parseFloat(e.target.value) || 0;
                                                        updateMilestone(i, { estimatedPercent: p, amount: Math.round((totalAmount * p) / 100) });
                                                    }}
                                                    hint={`= ${formatPrice(m.amount || 0)}`}
                                                />
                                            ) : (
                                                <Input
                                                    label="Сумма этапа, ₸"
                                                    type="number"
                                                    min={1}
                                                    value={m.amount || ''}
                                                    onChange={(e) => {
                                                        const a = parseInt(e.target.value) || 0;
                                                        updateMilestone(i, { amount: a, estimatedPercent: totalAmount ? Math.round(sharePercent(a, totalAmount) * 100) / 100 : 0 });
                                                    }}
                                                    hint={`${share.toLocaleString('ru-RU', { maximumFractionDigits: 1 })}% от общей суммы`}
                                                />
                                            )}
                                            <Input label="Срок" type="date" value={m.dueDate ?? ''} onChange={(e) => updateMilestone(i, { dueDate: e.target.value || undefined })} />
                                            <div className={styles.moveBtns}>
                                                <Button size="sm" variant="ghost" aria-label="Выше" title="Выше" onClick={() => { moveMilestone(i, -1); setOpen(i - 1); }} disabled={i === 0}><ArrowUp size={16} /></Button>
                                                <Button size="sm" variant="ghost" aria-label="Ниже" title="Ниже" onClick={() => { moveMilestone(i, 1); setOpen(i + 1); }} disabled={i === milestones.length - 1}><ArrowDown size={16} /></Button>
                                                <Button size="sm" variant="ghost" aria-label="Удалить этап" title="Удалить этап" onClick={() => { removeMilestone(i); setOpen(null); }} disabled={milestones.length === 1}><Trash2 size={16} /></Button>
                                            </div>
                                        </div>
                                        <div>
                                            <span className={styles.label}>Критерии приёмки</span>
                                            <p className="text-secondary" style={{ fontSize: 13, marginBottom: 8 }}>
                                                По ним вы будете принимать этап. Они войдут в договор. Нужен хотя бы один критерий.
                                            </p>
                                            <CriteriaEditor value={m.criteria ?? []} onChange={(criteria) => updateMilestone(i, { criteria })} />
                                        </div>
                                    </div>
                                )}
                            </li>
                        );
                    })}
                </ol>

                <Button variant="secondary" icon={<Plus size={16} />} onClick={() => { addMilestone(); setOpen(milestones.length); }} disabled={milestones.length >= 20}>
                    Добавить этап
                </Button>

                <div className={cx(styles.total, balanced ? styles.totalOk : styles.totalWarn)}>
                    <span>Распределено</span>
                    <span className="tabular">{formatPrice(assigned)} из {formatPrice(totalAmount)}</span>
                </div>
                {!balanced && <Banner tone="warning">{assigned > totalAmount ? 'Больше общей суммы на ' : 'Не хватает '}{formatPrice(Math.abs(totalAmount - assigned))}.</Banner>}
                {splitError && <Banner tone="danger">{splitError}</Banner>}
                {missingTitle >= 0 && <Banner tone="warning">Укажите название этапа {missingTitle + 1}.</Banner>}
                {missingCriteria.length > 0 && <Banner tone="warning">Добавьте хотя бы один критерий приёмки: {missingCriteria.join(', ')}.</Banner>}
            </Card>

            {saveError && <Banner tone="danger">{saveError}</Banner>}
            <div className={styles.footer}>
                {milestonesOnly ? (
                    <>
                        <Button variant="secondary" href={`/orders/${editingOrderId}`} disabled={saving}>Отмена</Button>
                        <Button onClick={saveMilestones} disabled={!canNext} isLoading={saving}>Сохранить этапы</Button>
                    </>
                ) : (
                    <>
                        <Button variant="secondary" onClick={prevStep}>Назад</Button>
                        <Button onClick={nextStep} disabled={!canNext}>Далее: бригада</Button>
                    </>
                )}
            </div>
        </div>
    );
}

// ─── Step 3 ─────────────────────────────────────────────────────────────────
function StepBrigade() {
    const { selectedBrigadeId, selectBrigade, nextStep, prevStep, city, assignMode, setAssignMode, specializations, setStep } = useOrderDraftStore();
    const { data: policy } = useSplitPolicy();
    const responsesEnabled = policy?.responsesEnabled !== false;
    const mode = responsesEnabled ? assignMode : 'catalog';
    const [onlyCity, setOnlyCity] = useState(true);
    const { data, isLoading } = useBrigades({ verified: true, size: 30, ...(onlyCity && city ? { city } : {}) }, mode === 'catalog');
    const brigades = data?.items ?? [];

    return (
        <div className={styles.form}>
            {responsesEnabled && (
                <Card title="Как найти бригаду" subtitle="Прямое назначение из каталога остаётся доступным.">
                    <div className={styles.modes} role="radiogroup" aria-label="Способ поиска бригады">
                        <button type="button" role="radio" aria-checked={mode === 'publish'} className={cx(styles.mode, mode === 'publish' && styles.modeOn)} onClick={() => setAssignMode('publish')}>
                            <Megaphone size={20} />
                            <span className={styles.modeText}>
                                <span className={styles.brigadeName}>Опубликовать заказ — бригады откликнутся сами</span>
                                <span className="text-secondary">Заказ увидят верифицированные бригады вашего города. Вы сравните отклики и выберете исполнителя. Адрес скрыт до выбора.</span>
                            </span>
                        </button>
                        <button type="button" role="radio" aria-checked={mode === 'catalog'} className={cx(styles.mode, mode === 'catalog' && styles.modeOn)} onClick={() => setAssignMode('catalog')}>
                            <Check size={20} />
                            <span className={styles.modeText}>
                                <span className={styles.brigadeName}>Выбрать бригаду из каталога</span>
                                <span className="text-secondary">Заказ получит одна бригада: она примет его, предложит свою разбивку или откажется.</span>
                            </span>
                        </button>
                    </div>
                    {mode === 'publish' && specializations.length === 0 && (
                        <Banner tone="warning" action={<Button size="sm" variant="secondary" onClick={() => setStep(1)}>Выбрать</Button>}>
                            Для публикации укажите от 1 до 3 специализаций заказа.
                        </Banner>
                    )}
                </Card>
            )}
            {mode === 'catalog' && <Card
                title="Выбор бригады"
                subtitle="Бригада получит заказ и сможет принять его, отказаться или предложить свою разбивку сумм. Можно пропустить и назначить позже."
                actions={city && (
                    <label className={styles.inline}>
                        <input type="checkbox" checked={onlyCity} onChange={(e) => setOnlyCity(e.target.checked)} /> Только {city}
                    </label>
                )}
            >
                {isLoading ? (
                    <PageLoader />
                ) : brigades.length === 0 ? (
                    <Empty title="Нет подходящих бригад" text="Сохраните заказ как черновик и назначьте бригаду позже из каталога." />
                ) : (
                    <div className={styles.brigades}>
                        {brigades.map((b) => {
                            const name = b.user?.fullName || 'Бригада';
                            const selected = selectedBrigadeId === b.userId;
                            return (
                                <button
                                    key={b.id}
                                    type="button"
                                    className={cx(styles.brigade, selected && styles.brigadeOn)}
                                    onClick={() => selectBrigade(selected ? '' : b.userId, selected ? '' : name)}
                                    aria-pressed={selected}
                                >
                                    <Avatar name={name} src={b.user?.avatarUrl} size="md" />
                                    <span className={styles.brigadeText}>
                                        <span className={styles.brigadeName}>{name} {b.isVerified && <BadgeCheck size={14} className={styles.verified} />}</span>
                                        <span className="text-secondary">
                                            <Star size={12} className={styles.star} /> {b.rating ? b.rating.toFixed(1).replace('.', ',') : '—'} · {b.totalOrders} заказов{b.user?.city ? ` · ${b.user.city}` : ''}
                                        </span>
                                        <span className={styles.specs}>{b.specializations?.slice(0, 3).map((s) => SPECIALIZATION_LABELS[s]).join(' · ')}</span>
                                    </span>
                                    <span className={cx(styles.check, selected && styles.checkOn)}>{selected && <Check size={14} />}</span>
                                </button>
                            );
                        })}
                    </div>
                )}
            </Card>}
            <div className={styles.footer}>
                <Button variant="secondary" onClick={prevStep}>Назад</Button>
                <Button onClick={nextStep}>{mode === 'publish' || selectedBrigadeId ? 'Далее: проверка' : 'Пропустить'}</Button>
            </div>
        </div>
    );
}

// ─── Step 4 ─────────────────────────────────────────────────────────────────
function StepReview() {
    const router = useRouter();
    const queryClient = useQueryClient();
    const { title, description, address, city, totalAmount, milestones, selectedBrigadeId, selectedBrigadeName, editingOrderId, specializations, assignMode, prevStep, setStep, reset } = useOrderDraftStore();
    const { data: policy } = useSplitPolicy();
    const publishMode = policy?.responsesEnabled !== false && assignMode === 'publish';
    const [busy, setBusy] = useState<'draft' | 'send' | 'publish' | null>(null);
    const [error, setError] = useState('');

    const save = async (action: 'draft' | 'send' | 'publish') => {
        setBusy(action);
        setError('');
        let orderId = editingOrderId;
        try {
            const details = { title, description, address, city, totalAmount, specializations };
            const isNewOrder = !orderId;
            if (orderId) {
                await ordersApi.update(orderId, details);
            } else {
                const order = await ordersApi.create(details);
                orderId = order.id;
                // Если этапы не сохранятся, повторная попытка обновит этот же черновик, а не создаст новый
                useOrderDraftStore.setState({ editingOrderId: order.id });
            }
            await ordersApi.createMilestones(orderId, milestones.map((m, i) => ({
                title: m.title.trim(),
                description: m.description || undefined,
                amount: m.amount,
                percentOfTotal: totalAmount ? Math.round(sharePercent(m.amount, totalAmount) * 100) / 100 : undefined,
                sortOrder: i,
                dueDate: m.dueDate || undefined,
                criteria: cleanCriteria(m.criteria),
            })));
            if (isNewOrder) track({ name: 'order_create', amount_bucket: amountBucket(totalAmount), milestones_count: milestones.length });
            if (action === 'send' && selectedBrigadeId) {
                await ordersApi.assignBrigade(orderId, selectedBrigadeId);
                track({ name: 'order_assign' });
            }
            if (action === 'publish') {
                await ordersApi.publish(orderId);
                track({ name: 'order_publish', specializations_count: specializations.length });
            }
            queryClient.invalidateQueries({ queryKey: orderKeys.all });
            reset();
            router.push(`/orders/${orderId}`);
        } catch (err) {
            setError(apiErrorMessage(err, 'Не удалось сохранить заказ. Попробуйте ещё раз.'));
        } finally {
            setBusy(null);
        }
    };

    return (
        <div className={styles.form}>
            <Card title="Основное" actions={<Button size="sm" variant="ghost" onClick={() => setStep(1)}>Изменить</Button>}>
                <dl className={styles.dl}>
                    <dt>Название</dt><dd>{title}</dd>
                    {description && <><dt>Описание</dt><dd>{description}</dd></>}
                    <dt>Адрес</dt><dd>{city}, {address}</dd>
                    <dt>Общая сумма</dt><dd className={styles.totalValue}>{formatPrice(totalAmount)}</dd>
                    {specializations.length > 0 && <><dt>Специализации</dt><dd>{specializations.map((s) => SPECIALIZATION_LABELS[s]).join(' · ')}</dd></>}
                    <dt>Бригада</dt>
                    <dd>
                        {publishMode
                            ? 'Заказ будет опубликован — бригады откликнутся сами'
                            : selectedBrigadeName || 'Не выбрана — заказ сохранится как черновик'}
                    </dd>
                </dl>
            </Card>
            <Card title={`Этапы (${milestones.length})`} actions={<Button size="sm" variant="ghost" onClick={() => setStep(2)}>Изменить</Button>}>
                <SplitShareBar amounts={milestones.map((m) => m.amount)} total={totalAmount} />
                <ol className={styles.reviewList}>
                    {milestones.map((m, i) => {
                        const n = cleanCriteria(m.criteria).length;
                        return (
                            <li key={i}>
                                <div className={styles.reviewRow}>
                                    <span className={styles.strong}>{i + 1}. {m.title}</span>
                                    <span className="tabular">{formatPrice(m.amount)} · {sharePercent(m.amount, totalAmount).toLocaleString('ru-RU', { maximumFractionDigits: 1 })}%</span>
                                </div>
                                <span className="text-secondary">
                                    {m.dueDate ? `до ${formatDateShort(m.dueDate)} · ` : ''}Критериев приёмки: {n}
                                </span>
                            </li>
                        );
                    })}
                </ol>
            </Card>
            <Banner tone="info">
                Платформа не принимает деньги: после приёмки каждого этапа вы переводите оплату бригаде напрямую и отмечаете «Оплатил», бригада подтверждает получение.
            </Banner>
            {publishMode && specializations.length === 0 && (
                <Banner tone="warning" action={<Button size="sm" variant="secondary" onClick={() => setStep(1)}>Указать</Button>}>
                    Чтобы опубликовать заказ, выберите от 1 до 3 специализаций.
                </Banner>
            )}
            {error && <Banner tone="danger">{error}</Banner>}
            <div className={styles.footer}>
                <Button variant="secondary" onClick={prevStep} disabled={!!busy}>Назад</Button>
                <div className={styles.footerRight}>
                    <Button variant="secondary" onClick={() => save('draft')} isLoading={busy === 'draft'} disabled={!!busy}>Сохранить черновик</Button>
                    {publishMode ? (
                        <Button
                            variant="accent"
                            onClick={() => save('publish')}
                            isLoading={busy === 'publish'}
                            disabled={!!busy || specializations.length === 0}
                            icon={<Megaphone size={16} />}
                            title={specializations.length === 0 ? 'Укажите специализации заказа' : undefined}
                        >
                            Опубликовать
                        </Button>
                    ) : selectedBrigadeId && (
                        <Button variant="accent" onClick={() => save('send')} isLoading={busy === 'send'} disabled={!!busy} icon={<CheckCircle2 size={16} />}>
                            Отправить бригаде
                        </Button>
                    )}
                </div>
            </div>
        </div>
    );
}

// ─── Page ───────────────────────────────────────────────────────────────────
function NewOrderContent() {
    const params = useSearchParams();
    const editId = params.get('edit');
    const brigadeParam = params.get('brigade');
    const brigadeName = params.get('brigadeName');
    const { currentStep, editingOrderId, milestonesOnly, loadOrder, reset, selectBrigade } = useOrderDraftStore();
    const [loading, setLoading] = useState(!!editId && editId !== editingOrderId);
    const [loadError, setLoadError] = useState('');

    useEffect(() => {
        if (editId && editId !== useOrderDraftStore.getState().editingOrderId) {
            ordersApi.getById(editId)
                .then((o) => {
                    if (o.status !== 'DRAFT' && o.status !== 'PUBLISHED') setLoadError('Редактировать можно только черновик или опубликованный заказ.');
                    else loadOrder(o);
                })
                .catch(() => setLoadError('Не удалось загрузить черновик.'))
                .finally(() => setLoading(false));
        } else if (!editId && useOrderDraftStore.getState().editingOrderId) {
            reset();
        }
        if (brigadeParam) selectBrigade(brigadeParam, brigadeName ?? 'Выбранная бригада');
    }, [editId, brigadeParam, brigadeName, loadOrder, reset, selectBrigade]);

    if (loading) return <PageLoader />;

    const Step = milestonesOnly ? StepMilestones : [StepDetails, StepMilestones, StepBrigade, StepReview][currentStep - 1];

    return (
        <div className="container container-doc">
            <PageHeader
                crumbs={[{ label: 'Мои заказы', href: '/orders' }, { label: milestonesOnly ? 'Изменение этапов' : editingOrderId ? 'Редактирование черновика' : 'Новый заказ' }]}
                title={milestonesOnly ? 'Изменение этапов' : editingOrderId ? 'Редактирование заказа' : 'Создание заказа'}
                subtitle={milestonesOnly ? 'Описание, адрес, сумма и специализации опубликованного заказа не меняются.' : 'Заказ сохраняется как черновик, пока вы не опубликуете его или не отправите бригаде.'}
            />
            {loadError ? (
                <Banner tone="danger" action={<Link href="/orders" className={styles.link}>К заказам</Link>}>{loadError}</Banner>
            ) : (
                <>
                    {!milestonesOnly && <Card compact><Stepper steps={STEPS} current={currentStep - 1} /></Card>}
                    <Step />
                </>
            )}
        </div>
    );
}

export default function NewOrderPage() {
    return (
        <Suspense fallback={<PageLoader />}>
            <NewOrderContent />
        </Suspense>
    );
}
