import type { UserRole } from '@/types/auth';

export interface NavItem {
    href: string;
    label: string;
    /** Главное действие роли: оранжевая кнопка в шапке */
    accent?: boolean;
    /** Подсвечивать пункт и для вложенных путей */
    match?: (pathname: string) => boolean;
}

const startsWith = (prefix: string) => (p: string) => p === prefix || p.startsWith(prefix + '/');

export const PUBLIC_NAV: NavItem[] = [
    { href: '/brigades', label: 'Каталог бригад', match: startsWith('/brigades') },
    { href: '/#how', label: 'Как это работает' },
    { href: '/terms', label: 'Оферта' },
];

export const ROLE_NAV: Record<UserRole, NavItem[]> = {
    CUSTOMER: [
        {
            href: '/orders',
            label: 'Мои заказы',
            match: (p) => p === '/orders' || (p.startsWith('/orders/') && !p.startsWith('/orders/new')),
        },
        { href: '/orders/new', label: 'Создать заказ', accent: true },
        { href: '/design', label: 'Дизайн', match: startsWith('/design') },
        { href: '/brigades', label: 'Каталог бригад', match: startsWith('/brigades') },
        { href: '/disputes', label: 'Споры', match: startsWith('/disputes') },
    ],
    BRIGADE: [
        { href: '/feed', label: 'Лента заказов', match: (p) => startsWith('/feed')(p) || startsWith('/responses')(p) },
        { href: '/orders', label: 'Заказы', match: startsWith('/orders') },
        { href: '/profile/edit', label: 'Мой профиль', match: startsWith('/profile/edit') },
        { href: '/profile/requisites', label: 'Реквизиты', match: startsWith('/profile/requisites') },
        { href: '/disputes', label: 'Споры', match: startsWith('/disputes') },
    ],
    ADMIN: [
        { href: '/admin', label: 'Обзор', match: (p) => p === '/admin' },
        { href: '/admin/brigades', label: 'Верификация бригад', match: startsWith('/admin/brigades') },
        { href: '/admin/disputes', label: 'Споры', match: startsWith('/admin/disputes') },
        { href: '/admin/subscriptions', label: 'Подписки', match: startsWith('/admin/subscriptions') },
        { href: '/admin/prices', label: 'Цены', match: startsWith('/admin/prices') },
    ],
};

export const ROLE_LABELS: Record<UserRole, string> = {
    CUSTOMER: 'Заказчик',
    BRIGADE: 'Бригада',
    ADMIN: 'Администратор',
};

export const USER_MENU = [
    { href: '/profile', label: 'Профиль' },
    { href: '/profile/payments', label: 'Оплаты' },
    { href: '/notifications', label: 'Уведомления' },
    { href: '/profile/security', label: 'Безопасность' },
    { href: '/settings', label: 'Настройки' },
    { href: '/support', label: 'Поддержка' },
];

/** Страницы со своим полноэкранным макетом (без шапки и футера приложения) */
export const BARE_ROUTES = ['/login', '/register', '/verify-email', '/forgot-password', '/offline'];
