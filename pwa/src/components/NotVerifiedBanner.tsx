'use client';

import React from 'react';
import { Button } from '@/components/Button';
import { Banner } from '@/components/ui';
import { apiErrorCode, BRIGADE_NOT_VERIFIED_CODE } from '@/utils/splitPolicy';

/** Лента и отклики недоступны неверифицированной бригаде: бэкенд отвечает 403 / BRIGADE_002 */
export function isNotVerifiedError(err: unknown): boolean {
    const status = (err as { response?: { status?: number } })?.response?.status;
    return status === 403 || apiErrorCode(err) === BRIGADE_NOT_VERIFIED_CODE;
}

export function NotVerifiedBanner() {
    return (
        <Banner
            tone="warning"
            title="Лента откроется после верификации"
            action={<Button size="sm" href="/profile/verify/documents">Загрузить документы</Button>}
        >
            Заказы видят только верифицированные бригады. Загрузите документы, и после проверки вы сможете откликаться.
        </Banner>
    );
}
