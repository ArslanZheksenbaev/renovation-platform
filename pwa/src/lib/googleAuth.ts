import type { UserRole } from '@/types/auth';

export const GOOGLE_OAUTH_KEY = 'google_oauth';
const GOOGLE_AUTH_URL = 'https://accounts.google.com/o/oauth2/v2/auth';

export interface GoogleOAuthSession {
    state: string;
    nonce: string;
    codeVerifier: string;
    mode: 'login' | 'link';
    from?: string;
    role?: UserRole;
}

export interface StartGoogleAuthParams {
    mode: 'login' | 'link';
    from?: string;
    role?: UserRole;
    clientId: string | null;
    providerMode: 'google' | 'stub';
}

function base64url(bytes: Uint8Array): string {
    let s = '';
    bytes.forEach((b) => { s += String.fromCharCode(b); });
    return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function randomToken(byteLength: number): string {
    return base64url(crypto.getRandomValues(new Uint8Array(byteLength)));
}

/** code_verifier: 64 символа из алфавита RFC 7636 */
function randomVerifier(length = 64): string {
    const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~';
    const bytes = crypto.getRandomValues(new Uint8Array(length));
    let out = '';
    bytes.forEach((b) => { out += alphabet[b % alphabet.length]; });
    return out;
}

async function challengeFor(verifier: string): Promise<string> {
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier));
    return base64url(new Uint8Array(digest));
}

export function googleRedirectUri(): string {
    return `${window.location.origin}/auth/google/callback`;
}

/**
 * Только локальные пути; защита от open redirect. Браузер превращает `\` в `/` и вырезает табы и переводы строк,
 * поэтому `/\evil.com` и `/<TAB>/evil.com` стали бы `//evil.com` — такие строки отклоняем до разбора.
 */
export function safeFrom(from: string | null | undefined): string | undefined {
    if (!from || !/^\/(?![/\\])[^\s\\]*$/.test(from)) return undefined;
    if (typeof window === 'undefined') return from;
    try {
        const url = new URL(from, window.location.origin);
        return url.origin === window.location.origin ? url.pathname + url.search + url.hash : undefined;
    } catch {
        return undefined;
    }
}

export async function startGoogleAuth(params: StartGoogleAuthParams): Promise<void> {
    const state = randomToken(32);
    const nonce = randomToken(32);
    const codeVerifier = randomVerifier(64);

    const session: GoogleOAuthSession = {
        state,
        nonce,
        codeVerifier,
        mode: params.mode,
        from: safeFrom(params.from),
        role: params.role,
    };
    sessionStorage.setItem(GOOGLE_OAUTH_KEY, JSON.stringify(session));

    if (params.providerMode === 'stub') {
        window.location.assign(`/auth/google/stub?state=${encodeURIComponent(state)}`);
        return;
    }
    if (!params.clientId) throw new Error('Google client id is not configured');

    const query = new URLSearchParams({
        client_id: params.clientId,
        redirect_uri: googleRedirectUri(),
        response_type: 'code',
        scope: 'openid email profile',
        state,
        nonce,
        code_challenge: await challengeFor(codeVerifier),
        code_challenge_method: 'S256',
        prompt: 'select_account',
    });
    window.location.assign(`${GOOGLE_AUTH_URL}?${query.toString()}`);
}

export function readGoogleSession(): GoogleOAuthSession | null {
    try {
        const raw = sessionStorage.getItem(GOOGLE_OAUTH_KEY);
        return raw ? (JSON.parse(raw) as GoogleOAuthSession) : null;
    } catch {
        return null;
    }
}

export function clearGoogleSession(): void {
    sessionStorage.removeItem(GOOGLE_OAUTH_KEY);
}

/** Встроенные браузеры (webview) — Google в них блокирует OAuth (disallowed_useragent) */
export function isEmbeddedBrowser(): boolean {
    if (typeof navigator === 'undefined') return false;
    const ua = navigator.userAgent || '';
    return /Instagram|FBAN|FBAV|FB_IAB|WhatsApp|Telegram|Line\/|; wv\)/i.test(ua);
}

/** Текст ошибки Google-входа по коду бэкенда */
export function googleErrorText(code: string | undefined, status?: number): string {
    switch (code) {
        case 'AUTH_005': return 'Этот email уже зарегистрирован';
        case 'AUTH_006': return 'Этот телефон уже зарегистрирован';
        case 'AUTH_007': return 'Аккаунт заблокирован. Напишите в поддержку';
        case 'AUTH_008':
        case 'AUTH_009': return 'Не удалось войти через Google. Попробуйте ещё раз';
        case 'AUTH_010': return 'Подтвердите email в аккаунте Google и попробуйте снова';
        case 'AUTH_011': return 'Для этого аккаунта вход через Google недоступен';
        case 'AUTH_012': return 'К аккаунту уже привязан другой Google-аккаунт';
        case 'AUTH_013': return 'Этот Google-аккаунт уже привязан к другому пользователю';
        case 'AUTH_014': return 'Прошло слишком много времени';
        case 'AUTH_015': return 'Нельзя отвязать единственный способ входа';
        case 'AUTH_016': return 'Вход через Google сейчас недоступен';
        case 'GENERAL_005': return 'Слишком много попыток, попробуйте позже';
        default:
            if (status === 429) return 'Слишком много попыток, попробуйте позже';
            return 'Не удалось выполнить действие. Попробуйте ещё раз';
    }
}

export function apiErrorCode(err: unknown): { code?: string; status?: number; noResponse: boolean } {
    const e = err as { response?: { status?: number; data?: { code?: string } } };
    return { code: e?.response?.data?.code, status: e?.response?.status, noResponse: !e?.response };
}
