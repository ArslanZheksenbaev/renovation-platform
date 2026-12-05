'use client';

import React, { useEffect, useRef, useState } from 'react';
import Link from 'next/link';
import { usePathname, useRouter } from 'next/navigation';
import { Bell, ChevronDown, LogOut, Menu, Search, ShieldCheck, X } from 'lucide-react';
import { useAuthStore } from '@/store/auth';
import { authApi } from '@/api/auth.api';
import {
    useMarkAllNotificationsRead,
    useMarkNotificationRead,
    useNotifications,
    useUnreadCount,
} from '@/hooks/useNotifications';
import { useSplitPolicy } from '@/hooks/useSplitProposals';
import { formatRelativeTime, getInitials } from '@/utils/format';
import { PUBLIC_NAV, ROLE_LABELS, ROLE_NAV, USER_MENU, type NavItem } from './nav';
import styles from './AppShell.module.css';

function isActive(item: NavItem, pathname: string): boolean {
    return item.match ? item.match(pathname) : pathname === item.href;
}

/** Закрывает выпадающее меню по клику снаружи и по Escape */
function useDismiss(open: boolean, close: () => void) {
    const ref = useRef<HTMLDivElement>(null);
    useEffect(() => {
        if (!open) return;
        const onClick = (e: MouseEvent) => {
            if (ref.current && !ref.current.contains(e.target as Node)) close();
        };
        const onKey = (e: KeyboardEvent) => e.key === 'Escape' && close();
        document.addEventListener('mousedown', onClick);
        document.addEventListener('keydown', onKey);
        return () => {
            document.removeEventListener('mousedown', onClick);
            document.removeEventListener('keydown', onKey);
        };
    }, [open, close]);
    return ref;
}

export function Logo() {
    return (
        <Link href="/" className={styles.logo}>
            <span className={styles.logoMark}><ShieldCheck size={20} /></span>
            <span className={styles.logoText}>StroyCheck KZ</span>
        </Link>
    );
}

function NotificationsMenu() {
    const router = useRouter();
    const [open, setOpen] = useState(false);
    const ref = useDismiss(open, () => setOpen(false));
    const { data: unread = 0 } = useUnreadCount();
    const { data } = useNotifications(0, 5);
    const markRead = useMarkNotificationRead();
    const markAll = useMarkAllNotificationsRead();
    const items = data?.items ?? [];

    return (
        <div className={`${styles.dropdownWrap} ${styles.notifWrap}`} ref={ref}>
            <button
                type="button"
                aria-label="Уведомления"
                aria-expanded={open}
                className={styles.iconButton}
                onClick={() => setOpen((v) => !v)}
            >
                <Bell size={20} />
                {unread > 0 && <span className={styles.counter}>{unread > 99 ? '99+' : unread}</span>}
            </button>
            {open && (
                <div className={`${styles.dropdown} ${styles.notifDropdown}`} role="menu">
                    <div className={styles.dropdownHeader}>
                        <span>Уведомления</span>
                        {unread > 0 && (
                            <button type="button" className={styles.linkButton} onClick={() => markAll.mutate()}>
                                Прочитать все
                            </button>
                        )}
                    </div>
                    {items.length === 0 ? (
                        <p className={styles.dropdownEmpty}>Новых уведомлений нет</p>
                    ) : (
                        items.map((n) => (
                            <button
                                key={n.id}
                                type="button"
                                className={`${styles.notifItem} ${n.isRead ? '' : styles.notifUnread}`}
                                onClick={() => {
                                    if (!n.isRead) markRead.mutate(n.id);
                                    setOpen(false);
                                    if (n.link) router.push(n.link);
                                }}
                            >
                                <span className={styles.notifTitle}>{n.title}</span>
                                <span className={styles.notifBody}>{n.body}</span>
                                <span className={styles.notifTime}>{formatRelativeTime(n.createdAt)}</span>
                            </button>
                        ))
                    )}
                    <Link href="/notifications" className={styles.dropdownFooter} onClick={() => setOpen(false)}>
                        Все уведомления
                    </Link>
                </div>
            )}
        </div>
    );
}

function UserMenu() {
    const router = useRouter();
    const { user, logout } = useAuthStore();
    const [open, setOpen] = useState(false);
    const ref = useDismiss(open, () => setOpen(false));
    if (!user) return null;

    const handleLogout = async () => {
        try {
            await authApi.logout();
        } catch {
            // Токены всё равно удаляем локально
        }
        logout();
        router.push('/login');
    };

    return (
        <div className={styles.dropdownWrap} ref={ref}>
            <button
                type="button"
                className={styles.userButton}
                aria-expanded={open}
                onClick={() => setOpen((v) => !v)}
            >
                <span className={styles.avatar}>
                    {user.avatarUrl
                        // eslint-disable-next-line @next/next/no-img-element
                        ? <img src={user.avatarUrl} alt="" />
                        : getInitials(user.fullName)}
                </span>
                <span className={styles.userText}>
                    <span className={styles.userName}>{user.fullName}</span>
                    <span className={styles.userRole}>
                        {ROLE_LABELS[user.role]}{user.city ? ` · ${user.city}` : ''}
                    </span>
                </span>
                <ChevronDown size={16} className={styles.userChevron} />
            </button>
            {open && (
                <div className={`${styles.dropdown} ${styles.userDropdown}`} role="menu">
                    {USER_MENU.map((item) => (
                        <Link key={item.href} href={item.href} className={styles.menuItem} onClick={() => setOpen(false)}>
                            {item.label}
                        </Link>
                    ))}
                    <button type="button" className={`${styles.menuItem} ${styles.menuDanger}`} onClick={handleLogout}>
                        <LogOut size={16} /> Выйти
                    </button>
                </div>
            )}
        </div>
    );
}

function SearchBox() {
    const router = useRouter();
    const [q, setQ] = useState('');
    return (
        <form
            className={styles.search}
            role="search"
            onSubmit={(e) => {
                e.preventDefault();
                router.push(q.trim() ? `/orders?q=${encodeURIComponent(q.trim())}` : '/orders');
            }}
        >
            <Search size={16} className={styles.searchIcon} />
            <input
                type="search"
                value={q}
                onChange={(e) => setQ(e.target.value)}
                placeholder="Поиск заказа…"
                aria-label="Поиск заказа"
            />
        </form>
    );
}

export function AppHeader({ variant = 'default' }: { variant?: 'default' | 'overlay' }) {
    const pathname = usePathname();
    const { user, isAuthenticated } = useAuthStore();
    const [mobileOpen, setMobileOpen] = useState(false);
    const overlay = variant === 'overlay';
    // На лендинге шапка прозрачная поверх hero; после ~24 px скролла (или с открытым меню) получает фон и blur
    const [scrolled, setScrolled] = useState(false);
    useEffect(() => {
        if (!overlay) return;
        const onScroll = () => setScrolled(window.scrollY > 24);
        onScroll();
        window.addEventListener('scroll', onScroll, { passive: true });
        return () => window.removeEventListener('scroll', onScroll);
    }, [overlay]);
    // Лента и отклики можно выключить на бэкенде (ТЗ-4): флаг приходит вместе с политикой разбивки
    const { data: policy } = useSplitPolicy(isAuthenticated && user?.role === 'BRIGADE');
    const nav = (isAuthenticated && user ? ROLE_NAV[user.role] : PUBLIC_NAV)
        .filter((item) => item.href !== '/feed' || policy?.responsesEnabled !== false);

    const links = nav.map((item) => (
        <Link
            key={item.href}
            href={item.href}
            onClick={() => setMobileOpen(false)}
            className={`${styles.navLink} ${item.accent ? styles.navAccent : ''} ${isActive(item, pathname) ? styles.navActive : ''}`}
        >
            {item.label}
        </Link>
    ));

    return (
        <header className={`${styles.header} ${overlay ? styles.headerOverlay : ''} ${overlay && (scrolled || mobileOpen) ? styles.headerSolid : ''}`}>
            <div className={styles.headerInner}>
                <div className={styles.headerLeft}>
                    <Logo />
                    <nav className={styles.nav} aria-label="Основная навигация">{links}</nav>
                </div>

                <div className={styles.headerRight}>
                    {isAuthenticated && user ? (
                        <>
                            {user.role !== 'ADMIN' && <SearchBox />}
                            <NotificationsMenu />
                            <span className={styles.divider} />
                            <UserMenu />
                        </>
                    ) : (
                        <>
                            <Link href="/login" className={styles.btnGhost}>Войти</Link>
                            <Link href="/register" className={styles.btnPrimary}>Регистрация</Link>
                        </>
                    )}
                    <button
                        type="button"
                        className={`${styles.iconButton} ${styles.burger}`}
                        aria-label="Меню"
                        aria-expanded={mobileOpen}
                        onClick={() => setMobileOpen((v) => !v)}
                    >
                        {mobileOpen ? <X size={20} /> : <Menu size={20} />}
                    </button>
                </div>
            </div>
            {mobileOpen && <nav className={styles.mobileNav} aria-label="Меню">{links}</nav>}
        </header>
    );
}
