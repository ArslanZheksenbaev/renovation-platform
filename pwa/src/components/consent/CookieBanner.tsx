'use client';

import Link from 'next/link';
import { X } from 'lucide-react';
import { Button } from '@/components/Button';
import { useConsentStore } from '@/lib/analytics/consent';
import { CookieSettingsModal } from './CookieSettingsModal';
import styles from './consent.module.css';

/** Плашка согласия на cookie внизу экрана + модалка настроек. Нижней навигации в вебе нет, отступ — только safe-area. */
export function CookieBanner() {
    const ready = useConsentStore((s) => s.ready);
    const consent = useConsentStore((s) => s.consent);
    const accept = useConsentStore((s) => s.accept);
    const rejectAll = useConsentStore((s) => s.rejectAll);
    const openSettings = useConsentStore((s) => s.openSettings);

    return (
        <>
            {ready && !consent && (
                <div className={styles.banner} role="dialog" aria-modal="false" aria-labelledby="cookie-banner-title" aria-describedby="cookie-banner-text">
                    <div className={styles.bannerInner}>
                        <div className={styles.bannerBody}>
                            <p id="cookie-banner-title" className={styles.bannerTitle}>Мы используем cookie</p>
                            <p id="cookie-banner-text" className={styles.bannerText}>
                                Необходимые cookie нужны для работы сайта. С вашего согласия мы также используем аналитические, чтобы понимать,
                                что улучшать. Подробнее — в <Link href="/cookies">политике cookie</Link>.
                            </p>
                        </div>
                        <div className={styles.bannerActions}>
                            <Button onClick={accept}>Принять все</Button>
                            <Button onClick={rejectAll}>Только необходимые</Button>
                            <button type="button" className={styles.settingsLink} onClick={openSettings}>Настроить</button>
                        </div>
                        <button type="button" className={styles.close} onClick={rejectAll} aria-label="Закрыть: только необходимые cookie">
                            <X size={18} />
                        </button>
                    </div>
                </div>
            )}
            <CookieSettingsModal />
        </>
    );
}
