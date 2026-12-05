import { NextRequest, NextResponse } from 'next/server';

// Публичные роуты — не требуют авторизации
const PUBLIC_ROUTES = ['/', '/login', '/register', '/offline', '/terms', '/privacy', '/support', '/cookies', '/auth/google/callback', '/auth/google/stub', '/register/google'];

// Публичные разделы целиком (каталог и профили бригад открыты гостям)
const PUBLIC_PREFIXES = ['/brigades'];

// Роут для авторизованных (при попытке зайти на /login будет редирект)
const AUTH_ROUTES = ['/login', '/register'];

export function middleware(request: NextRequest) {
    const { pathname } = request.nextUrl;

    // Пропускаем статику, _next, API роуты
    if (
        pathname.startsWith('/_next') ||
        pathname.startsWith('/api') ||
        pathname.includes('.') // статические файлы (иконки, manifest и т.д.)
    ) {
        return NextResponse.next();
    }

    // Читаем токен из cookie (предпочтительно) или из localStorage (через заголовок)
    // Поскольку храним в localStorage — проверяем кастомный заголовок X-Auth-Token
    // который выставляем при каждом запросе, либо просто разрешаем клиенту управлять редиректом
    // В production лучше перейти на httpOnly cookie
    const accessToken = request.cookies.get('access_token')?.value;

    const isPublic =
        PUBLIC_ROUTES.some((route) => pathname === route) ||
        PUBLIC_PREFIXES.some((prefix) => pathname === prefix || pathname.startsWith(prefix + '/'));
    const isAuthRoute = AUTH_ROUTES.some((route) => pathname === route);

    // Если нет токена и роут закрытый — редирект на login
    if (!accessToken && !isPublic) {
        const loginUrl = new URL('/login', request.url);
        loginUrl.searchParams.set('from', pathname);
        return NextResponse.redirect(loginUrl);
    }

    // Если есть токен и пытается открыть login/register — редирект на главную
    if (accessToken && isAuthRoute) {
        return NextResponse.redirect(new URL('/orders', request.url));
    }

    return NextResponse.next();
}

export const config = {
    // Применяем middleware ко всем роутам кроме статики
    matcher: ['/((?!_next/static|_next/image|favicon.ico|icon|manifest).*)'],
};
