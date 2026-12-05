const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const NUMERIC = /^\d+$/;

/** Фактический путь → шаблон: UUID и числовые сегменты становятся [id]. Query отбрасывается. */
export function toRouteTemplate(pathname: string): string {
    const clean = pathname.split(/[?#]/)[0] || '/';
    const segments = clean.split('/').map((seg) => (UUID.test(seg) || NUMERIC.test(seg) ? '[id]' : seg));
    const joined = segments.join('/');
    return joined.length > 1 ? joined.replace(/\/+$/, '') || '/' : '/';
}

const TITLES: Record<string, string> = {
    '/': 'Главная',
    '/login': 'Вход',
    '/register': 'Регистрация',
    '/register/google': 'Регистрация через Google',
    '/auth/google/callback': 'Вход через Google',
    '/auth/google/stub': 'Вход через Google',
    '/offline': 'Нет соединения',
    '/terms': 'Оферта',
    '/privacy': 'Политика конфиденциальности',
    '/cookies': 'Cookie',
    '/support': 'Поддержка',
    '/orders': 'Мои заказы',
    '/orders/new': 'Создание заказа',
    '/orders/[id]': 'Заказ',
    '/orders/[id]/accept': 'Принятие заказа',
    '/orders/[id]/reject': 'Отказ от заказа',
    '/orders/[id]/contract': 'Договор',
    '/feed': 'Лента заказов',
    '/feed/[id]': 'Заказ в ленте',
    '/responses': 'Мои отклики',
    '/brigades': 'Каталог бригад',
    '/brigades/[id]': 'Бригада',
    '/disputes': 'Споры',
    '/disputes/[id]': 'Спор',
    '/notifications': 'Уведомления',
    '/settings': 'Настройки',
    '/profile': 'Профиль',
    '/profile/edit': 'Редактирование профиля',
    '/profile/security': 'Безопасность',
    '/profile/phone': 'Телефон',
    '/profile/payments': 'Оплаты',
    '/profile/verify': 'Подтверждение email',
    '/profile/verify/documents': 'Верификация бригады',
};

/** Статичное название раздела: заголовки заказов и имена в аналитику не попадают */
export function routeTitle(template: string): string {
    if (TITLES[template]) return TITLES[template];
    if (template.startsWith('/admin')) return 'Админка';
    if (template.startsWith('/profile')) return 'Профиль';
    if (template.startsWith('/orders/')) return 'Заказ';
    return 'Другое';
}
