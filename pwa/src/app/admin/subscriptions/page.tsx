'use client';

import React, { useState } from 'react';
import { Crown } from 'lucide-react';
import { Button } from '@/components/Button';
import { ConfirmModal } from '@/components/Modal';
import { useToast } from '@/components/Toast';
import { designFailure } from '@/components/design/designErrors';
import { Badge, Banner, Card, Empty, Input, PageHeader, PageLoader, Table } from '@/components/ui';
import { useAdminSubscriptions, useGrantPro, useRevokePro } from '@/hooks/useDesign';
import { formatDateShort } from '@/utils/format';
import type { DesignSubscription } from '@/types/design.types';

function subState(s: DesignSubscription): { label: string; tone: 'success' | 'neutral' | 'danger' } {
    if (s.revokedAt) return { label: 'Отозвана', tone: 'danger' };
    if (s.active) return { label: 'Активна', tone: 'success' };
    if (new Date(s.startsAt).getTime() > Date.now()) return { label: 'Ожидает начала', tone: 'neutral' };
    return { label: 'Истекла', tone: 'neutral' };
}

export default function AdminSubscriptionsPage() {
    const toast = useToast();
    const [input, setInput] = useState('');
    const [email, setEmail] = useState('');
    const [days, setDays] = useState('30');
    const [comment, setComment] = useState('');
    const [revoking, setRevoking] = useState<DesignSubscription | null>(null);
    const { data, isFetching, isError } = useAdminSubscriptions(email);
    const grant = useGrantPro();
    const revoke = useRevokePro();

    const daysNum = Number(days);
    const daysValid = Number.isInteger(daysNum) && daysNum >= 1 && daysNum <= 365;

    const onGrant = (e: React.FormEvent) => {
        e.preventDefault();
        if (!email || !daysValid) return;
        grant.mutate(
            { email, days: daysNum, comment: comment.trim() || undefined },
            {
                onSuccess: () => {
                    toast.success('PRO выдан');
                    setComment('');
                },
                onError: (err) => {
                    const f = designFailure(err, 'Не удалось выдать PRO');
                    toast.error(f.kind === 'message' ? f.text : 'Не удалось выдать PRO');
                },
            },
        );
    };

    return (
        <div className="container">
            <PageHeader title="Подписки PRO" subtitle="PRO выдаётся вручную после оплаты (Kaspi). Найдите заказчика по email." />
            <div style={{ display: 'flex', flexDirection: 'column', gap: 'var(--space-lg)' }}>
                <Card>
                    <form
                        style={{ display: 'flex', flexWrap: 'wrap', gap: 12, alignItems: 'flex-end' }}
                        onSubmit={(e) => {
                            e.preventDefault();
                            setEmail(input.trim().toLowerCase());
                        }}
                    >
                        <Input
                            label="Email заказчика"
                            type="email"
                            placeholder="customer@example.com"
                            value={input}
                            onChange={(e) => setInput(e.target.value)}
                            style={{ minWidth: 240 }}
                            className="grow"
                        />
                        <Button type="submit" disabled={!input.trim()}>Найти</Button>
                    </form>
                </Card>

                {email && (
                    <>
                        <Card title={`Подписки: ${email}`}>
                            {isFetching && !data ? <PageLoader /> : isError ? (
                                <Banner tone="danger">Не удалось загрузить подписки. Проверьте email.</Banner>
                            ) : !data?.length ? (
                                <Empty icon={<Crown size={26} />} title="Подписок нет" text="Пользователь на тарифе FREE." />
                            ) : (
                                <Table>
                                    <thead>
                                        <tr><th>Период</th><th>Статус</th><th>Комментарий</th><th /></tr>
                                    </thead>
                                    <tbody>
                                        {data.map((s) => {
                                            const st = subState(s);
                                            return (
                                                <tr key={s.id}>
                                                    <td className="tabular">{formatDateShort(s.startsAt)} — {formatDateShort(s.endsAt)}</td>
                                                    <td><Badge tone={st.tone} size="sm">{st.label}</Badge></td>
                                                    <td>{s.comment ?? '—'}</td>
                                                    <td>
                                                        {st.label === 'Активна' || st.label === 'Ожидает начала' ? (
                                                            <Button size="sm" variant="danger" onClick={() => { setRevoking(s); }}>Отозвать</Button>
                                                        ) : null}
                                                    </td>
                                                </tr>
                                            );
                                        })}
                                    </tbody>
                                </Table>
                            )}
                        </Card>

                        <Card title="Выдать PRO" subtitle="Если у пользователя уже есть активная подписка, новая начнётся после её окончания.">
                            <form onSubmit={onGrant} style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                                <Input
                                    label="Срок, дней"
                                    type="number"
                                    inputMode="numeric"
                                    min={1}
                                    max={365}
                                    value={days}
                                    onChange={(e) => setDays(e.target.value)}
                                    error={daysValid ? undefined : 'Целое число от 1 до 365'}
                                />
                                <Input
                                    label="Комментарий"
                                    placeholder="оплата Kaspi №…"
                                    maxLength={500}
                                    value={comment}
                                    onChange={(e) => setComment(e.target.value)}
                                />
                                <div><Button type="submit" isLoading={grant.isPending} disabled={!daysValid}>Выдать PRO</Button></div>
                            </form>
                        </Card>
                    </>
                )}
            </div>

            <ConfirmModal
                isOpen={!!revoking}
                onClose={() => setRevoking(null)}
                onConfirm={() =>
                    revoking &&
                    revoke.mutate(
                        { id: revoking.id },
                        {
                            onSuccess: () => {
                                toast.success('Подписка отозвана');
                                setRevoking(null);
                            },
                            onError: () => toast.error('Не удалось отозвать подписку'),
                        },
                    )
                }
                title="Отозвать подписку?"
                message="Пользователь сразу вернётся на тариф FREE."
                confirmLabel="Отозвать"
                destructive
                isLoading={revoke.isPending}
            />
        </div>
    );
}
