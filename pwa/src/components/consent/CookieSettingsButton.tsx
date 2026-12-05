'use client';

import { Button } from '@/components/Button';
import { useConsentStore } from '@/lib/analytics/consent';

/** Кнопка «Изменить выбор»: открывает модалку настроек cookie */
export function CookieSettingsButton() {
    const openSettings = useConsentStore((s) => s.openSettings);
    return <Button onClick={openSettings}>Изменить выбор</Button>;
}
