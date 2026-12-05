import React from 'react';
import Link from 'next/link';
import { CheckCircle2, ShieldCheck } from 'lucide-react';
import styles from './AuthLayout.module.css';

const POINTS = [
    'Договор с SMS-подписью и актами PDF',
    'Приёмка работ по критериям и фото',
    'Прямая оплата бригаде с фиксацией чека',
];

/** Макет страниц входа и регистрации: слева бренд-панель, справа форма */
export function AuthLayout({ children, wide }: { children: React.ReactNode; wide?: boolean }) {
    return (
        <div className={styles.layout}>
            <aside className={styles.brand}>
                <Link href="/" className={styles.logo}>
                    <span className={styles.logoMark}><ShieldCheck size={22} /></span>
                    <span className={styles.logoText}>StroyCheck KZ</span>
                </Link>
                <div className={styles.brandBody}>
                    <div className={styles.blueprint} aria-hidden>
                        <span className={styles.bpTitle}>План работ · 5 этапов</span>
                        {['Демонтаж', 'Электромонтаж', 'Штукатурка', 'Плитка', 'Отделка'].map((s, i) => (
                            <span key={s} className={styles.bpRow}>
                                <span className={styles.bpNum}>{i + 1}</span>{s}
                                <span className={styles.bpLine} />
                            </span>
                        ))}
                    </div>
                    <h2 className={styles.brandTitle}>Контроль каждого этапа ремонта</h2>
                    <ul className={styles.points}>
                        {POINTS.map((p) => (
                            <li key={p}><CheckCircle2 size={18} />{p}</li>
                        ))}
                    </ul>
                </div>
                <p className={styles.copy}>© {new Date().getFullYear()} StroyCheck KZ</p>
            </aside>
            <main className={styles.main}>
                <div className={`${styles.card} ${wide ? styles.cardWide : ''}`}>{children}</div>
            </main>
        </div>
    );
}

export const authStyles = styles;
