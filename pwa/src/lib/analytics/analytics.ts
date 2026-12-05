import type { AnalyticsEvent, TrackableEvent } from './events';
import { toRouteTemplate, routeTitle } from './routes';

const MEASUREMENT_ID = process.env.NEXT_PUBLIC_GA_MEASUREMENT_ID ?? '';
const DEBUG = process.env.NEXT_PUBLIC_ANALYTICS_DEBUG === 'true';

/** Адаптер провайдера аналитики. Второй провайдер добавляется новой реализацией, страницы не меняются. */
export interface AnalyticsAdapter {
    /** Провайдер настроен (задан ID измерения) */
    readonly configured: boolean;
    /** Согласие на аналитику выдано или отозвано */
    setConsent(granted: boolean): void;
    setUserRole(role: string | null): void;
    /** true — событие реально отправлено */
    send(name: string, params: Record<string, unknown>): boolean;
}

type GtagFn = (...args: unknown[]) => void;

declare global {
    interface Window {
        dataLayer?: unknown[];
        gtag?: GtagFn;
    }
}

const GA_COOKIE = /^(_ga|_ga_.+)$/;

/** Удаляет _ga и _ga_* на текущем домене и на родительском (GA ставит их на eTLD+1) */
export function deleteGaCookies(): void {
    if (typeof document === 'undefined') return;
    const host = window.location.hostname;
    const labels = host.split('.');
    const isIp = /^\d+(\.\d+){3}$/.test(host) || host.includes(':');
    const domains: (string | null)[] = [null];
    if (host !== 'localhost' && !isIp) {
        domains.push(host);
        if (labels.length > 2) domains.push(`.${labels.slice(-2).join('.')}`);
        else domains.push(`.${host}`);
    }
    const names = document.cookie
        .split('; ')
        .map((c) => c.split('=')[0])
        .filter((n) => GA_COOKIE.test(n));
    for (const name of names) {
        for (const domain of domains) {
            document.cookie = `${name}=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/${domain ? `; domain=${domain}` : ''}`;
        }
    }
}

function createGa4Adapter(): AnalyticsAdapter {
    let granted = false;
    let initialized = false;
    let role: string | null = null;

    // gtag.js ожидает в dataLayer именно объект arguments, а не массив
    const gtag = function () {
        window.dataLayer = window.dataLayer ?? [];
        // eslint-disable-next-line prefer-rest-params
        window.dataLayer.push(arguments);
    } as GtagFn;

    const applyRole = () => {
        if (initialized) gtag('set', 'user_properties', { user_role: role });
    };

    const init = () => {
        if (initialized || typeof window === 'undefined') return;
        initialized = true;
        window.dataLayer = window.dataLayer ?? [];
        window.gtag = gtag;
        gtag('consent', 'default', {
            analytics_storage: 'denied',
            ad_storage: 'denied',
            ad_user_data: 'denied',
            ad_personalization: 'denied',
        });
        gtag('consent', 'update', { analytics_storage: 'granted' });
        gtag('js', new Date());
        gtag('config', MEASUREMENT_ID, {
            send_page_view: false,
            allow_google_signals: false,
            allow_ad_personalization_signals: false,
        });
        applyRole();
    };

    return {
        configured: !!MEASUREMENT_ID,
        setConsent(value) {
            if (!MEASUREMENT_ID || typeof window === 'undefined') return;
            if (value === granted) return;
            granted = value;
            const disableKey = `ga-disable-${MEASUREMENT_ID}`;
            if (value) {
                (window as unknown as Record<string, unknown>)[disableKey] = false;
                if (initialized) gtag('consent', 'update', { analytics_storage: 'granted' });
                else init();
                applyRole();
            } else {
                (window as unknown as Record<string, unknown>)[disableKey] = true;
                if (initialized) gtag('consent', 'update', { analytics_storage: 'denied' });
                deleteGaCookies();
            }
        },
        setUserRole(value) {
            role = value;
            if (granted) applyRole();
        },
        send(name, params) {
            if (!granted || !initialized) return false;
            gtag('event', name, params);
            return true;
        },
    };
}

export const ga4Adapter: AnalyticsAdapter = createGa4Adapter();

const adapters: AnalyticsAdapter[] = [ga4Adapter];

function debug(...args: unknown[]) {
    if (DEBUG) console.debug('[analytics]', ...args);
}

/** ID измерения GA4 (пусто — аналитика выключена) */
export const gaMeasurementId = MEASUREMENT_ID;

export function setAnalyticsConsent(granted: boolean): void {
    adapters.forEach((a) => a.setConsent(granted));
    debug('consent', granted ? 'granted' : 'denied');
}

export function setUserRole(role: 'customer' | 'brigade' | 'admin' | null): void {
    adapters.forEach((a) => a.setUserRole(role));
    debug('user_role', role);
}

function dispatch(name: string, params: Record<string, unknown>): boolean {
    debug(name, params);
    return adapters.map((a) => a.send(name, params)).some(Boolean);
}

/** Отправить событие воронки. Вызывать только после успешного ответа API. */
export function track(event: TrackableEvent): void {
    const { name, ...params } = event;
    dispatch(name, params);
}

// ─── page_view ─────────────────────────────────────────────────────────────────
let utmParams: Record<string, string> | null | undefined;
let firstViewSent = false;

/** utm_* из первого URL загрузки: запоминаем до того, как SPA-навигация сотрёт query */
export function captureUtm(): void {
    if (utmParams !== undefined || typeof window === 'undefined') return;
    const q = new URLSearchParams(window.location.search);
    const map: Record<string, string> = {};
    const pairs: [string, string][] = [['utm_source', 'campaign_source'], ['utm_medium', 'campaign_medium'], ['utm_campaign', 'campaign_name']];
    for (const [from, to] of pairs) {
        const v = q.get(from);
        if (v) map[to] = v.slice(0, 100);
    }
    utmParams = Object.keys(map).length ? map : null;
}

function originOf(url: string): string | undefined {
    try {
        return url ? new URL(url).origin : undefined;
    } catch {
        return undefined;
    }
}

/** Просмотр страницы по шаблону маршрута: без query, без UUID, referrer — только origin */
export function pageView(path: string, title?: string): void {
    const template = toRouteTemplate(path);
    const page_title = title ?? routeTitle(template);
    const event: AnalyticsEvent = { name: 'page_view', page_path: template, page_title };
    const origin = window.location.origin;
    const params: Record<string, unknown> = {
        page_path: template,
        page_location: origin + template,
        page_title,
        page_referrer: firstViewSent ? origin : originOf(document.referrer),
    };
    if (!firstViewSent && utmParams) Object.assign(params, utmParams);

    if (dispatch(event.name, params)) firstViewSent = true;
}
