'use client';

import { useEffect } from 'react';
import Script from 'next/script';
import { usePathname } from 'next/navigation';
import { useAuthStore } from '@/store/auth';
import { useConsentStore } from '@/lib/analytics/consent';
import { captureUtm, gaMeasurementId, pageView, setAnalyticsConsent, setUserRole } from '@/lib/analytics/analytics';
import { roleParam } from '@/lib/analytics/events';

/**
 * Связывает согласие, роутер и аналитику. Тег gtag.js подключается только при analytics === true;
 * без согласия (и без NEXT_PUBLIC_GA_MEASUREMENT_ID) к доменам Google не уходит ни одного запроса.
 */
export function AnalyticsProvider() {
    const pathname = usePathname();
    const ready = useConsentStore((s) => s.ready);
    const init = useConsentStore((s) => s.init);
    const analytics = useConsentStore((s) => s.consent?.analytics === true);
    const role = useAuthStore((s) => s.user?.role ?? null);

    useEffect(() => {
        captureUtm();
        init();
    }, [init]);

    // Согласие -> consent default/update до подключения тега, отзыв -> denied и чистка _ga*
    useEffect(() => {
        if (!ready) return;
        setAnalyticsConsent(analytics);
    }, [ready, analytics]);

    useEffect(() => {
        setUserRole(role ? roleParam(role) : null);
    }, [role, analytics]);

    useEffect(() => {
        if (!ready || !analytics) return;
        pageView(pathname);
    }, [pathname, ready, analytics]);

    // Скрипт грузится по сети асинхронно, поэтому consent default/update из эффекта выше успевает выполниться раньше него
    if (!gaMeasurementId || !analytics) return null;
    return (
        <Script
            id="ga4-gtag"
            src={`https://www.googletagmanager.com/gtag/js?id=${encodeURIComponent(gaMeasurementId)}`}
            strategy="afterInteractive"
        />
    );
}
