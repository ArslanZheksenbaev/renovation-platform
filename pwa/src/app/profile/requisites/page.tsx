'use client';

import React, { useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Button } from '@/components/Button';
import { Banner, Card, Input, PageHeader, PageLoader, layout } from '@/components/ui';
import { useAuthStore } from '@/store/auth';
import { paymentsApi } from '@/api/payments.api';
import { paymentKeys, useMyRequisites } from '@/hooks/usePayments';
import type { BrigadeRequisites } from '@/types/payment.types';

const PHONE_RE = /^\+7\d{10}$/;
const IBAN_RE = /^KZ[0-9A-Z]{18}$/;

/** Реквизиты бригады: заказчик видит их только когда этап ждёт оплаты */
export default function RequisitesPage() {
    const { user } = useAuthStore();
    const isBrigade = user?.role === 'BRIGADE';
    const { data, isLoading } = useMyRequisites(isBrigade);

    return (
        <div className="container">
            <PageHeader
                crumbs={[{ label: 'Профиль', href: '/profile' }, { label: 'Реквизиты' }]}
                title="Реквизиты для оплаты"
                subtitle="Заказчик переводит оплату напрямую вам. Платформа деньги не принимает."
            />
            {!isBrigade ? (
                <Banner tone="neutral">Раздел доступен только бригадам.</Banner>
            ) : isLoading ? (
                <PageLoader />
            ) : (
                <RequisitesForm initial={data} />
            )}
        </div>
    );
}

function RequisitesForm({ initial }: { initial?: BrigadeRequisites }) {
    const queryClient = useQueryClient();
    const [kaspiPhone, setKaspiPhone] = useState(initial?.kaspiPhone ?? '');
    const [iban, setIban] = useState(initial?.iban ?? '');
    const [errors, setErrors] = useState<{ kaspi?: string; iban?: string }>({});
    const [saving, setSaving] = useState(false);
    const [message, setMessage] = useState<{ tone: 'success' | 'danger'; text: string } | null>(null);

    const submit = async (e: React.FormEvent) => {
        e.preventDefault();
        const phone = kaspiPhone.replace(/[\s()-]/g, '');
        const normIban = iban.replace(/\s/g, '').toUpperCase();
        const er: typeof errors = {};
        if (phone && !PHONE_RE.test(phone)) er.kaspi = 'Номер в формате +7XXXXXXXXXX';
        if (normIban && !IBAN_RE.test(normIban)) er.iban = 'IBAN: KZ и 18 символов';
        setErrors(er);
        if (Object.keys(er).length) return;
        setSaving(true);
        setMessage(null);
        try {
            await paymentsApi.updateMyRequisites({ kaspiPhone: phone || null, iban: normIban || null });
            queryClient.invalidateQueries({ queryKey: paymentKeys.requisites() });
            setMessage({ tone: 'success', text: 'Реквизиты сохранены.' });
        } catch (err) {
            const e2 = err as { response?: { data?: { message?: string } } };
            setMessage({ tone: 'danger', text: e2?.response?.data?.message || 'Не удалось сохранить реквизиты.' });
        } finally {
            setSaving(false);
        }
    };

    return (
        <div className={layout.sidebar}>
            <Card title="Куда переводить оплату">
                {!initial?.kaspiPhone && !initial?.iban && (
                    <Banner tone="warning">Реквизиты не указаны — заказчику придётся уточнять их у вас вручную.</Banner>
                )}
                {message && <Banner tone={message.tone}>{message.text}</Banner>}
                <form onSubmit={submit} className={layout.stack}>
                    <Input
                        label="Номер Kaspi для перевода"
                        mono
                        type="tel"
                        placeholder="+77071234567"
                        value={kaspiPhone}
                        onChange={(e) => setKaspiPhone(e.target.value)}
                        error={errors.kaspi}
                        hint="Формат +7XXXXXXXXXX"
                    />
                    <Input
                        label="IBAN (необязательно)"
                        mono
                        placeholder="KZ86125KZT5004100100"
                        value={iban}
                        onChange={(e) => setIban(e.target.value.toUpperCase())}
                        error={errors.iban}
                        hint="Для банковского перевода"
                        maxLength={24}
                    />
                    <div><Button type="submit" isLoading={saving} loadingText="Сохраняем…">Сохранить реквизиты</Button></div>
                </form>
            </Card>
            <Card as="aside" title="Кто видит реквизиты" compact>
                <p className="text-secondary" style={{ fontSize: 13 }}>
                    Заказчик видит реквизиты только тогда, когда этап принят и стал «К оплате». После перевода он
                    отмечает «Оплатил» и прикладывает чек, а вы подтверждаете «Получили».
                </p>
            </Card>
        </div>
    );
}
