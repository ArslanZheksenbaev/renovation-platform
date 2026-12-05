import React from 'react';
import Link from 'next/link';
import { t } from './landing.texts';
import styles from './landing.module.css';

/** Строка ссылок лендинга над общим футером (юридические ссылки остаются в AppFooter) */
export function LandingLinks() {
    return (
        <nav className={styles.links} aria-label={t.links.label}>
            <div className={styles.linksInner}>
                {t.links.items.map((l) => <Link key={l.href} href={l.href}>{l.label}</Link>)}
            </div>
        </nav>
    );
}
