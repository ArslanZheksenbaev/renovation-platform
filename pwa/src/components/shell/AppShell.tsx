'use client';

import React, { useEffect } from 'react';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useThemeStore } from '@/store/theme';
import { useConsentStore } from '@/lib/analytics/consent';
import { AppHeader } from './AppHeader';
import { BARE_ROUTES } from './nav';
import styles from './AppShell.module.css';

export function AppFooter() {
    const openCookieSettings = useConsentStore((s) => s.openSettings);
    return (
        <footer className={styles.footer}>
            <div className={styles.footerInner}>
                <span>Платформа не является стороной договора подряда и не принимает денежные средства.</span>
                <nav className={styles.footerLinks}>
                    <Link href="/terms">Оферта</Link>
                    <Link href="/privacy">Политика конфиденциальности</Link>
                    <Link href="/cookies">Cookie</Link>
                    <button type="button" className={styles.footerButton} onClick={openCookieSettings}>Настройки cookie</button>
                    <Link href="/support">Поддержка</Link>
                    <span>© {new Date().getFullYear()} StroyCheck KZ</span>
                </nav>
            </div>
        </footer>
    );
}

/** Общий каркас веб-версии: шапка по роли, контент, футер. Страницы входа и регистрации рисуют свой макет. */
export function AppShell({ children }: { children: React.ReactNode }) {
    const pathname = usePathname();
    const restoreTheme = useThemeStore((s) => s.restore);

    useEffect(() => {
        restoreTheme();
    }, [restoreTheme]);

    if (BARE_ROUTES.some((r) => pathname === r || pathname.startsWith(r + '/'))) {
        return <>{children}</>;
    }

    return (
        <div className={styles.shell}>
            <AppHeader variant={pathname === '/' ? 'overlay' : 'default'} />
            <main className={styles.main}>{children}</main>
            <AppFooter />
        </div>
    );
}
