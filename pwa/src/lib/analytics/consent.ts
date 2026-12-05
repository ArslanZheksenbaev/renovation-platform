import { create } from 'zustand';

/** Версия текста согласия: при её повышении баннер показывается заново */
export const CONSENT_VERSION = 1;
export const CONSENT_COOKIE = 'sc_consent';

const MAX_AGE_SECONDS = 60 * 60 * 24 * 365; // 12 месяцев

export interface Consent {
    v: number;
    analytics: boolean;
    ts: string;
}

function readCookie(name: string): string | null {
    if (typeof document === 'undefined') return null;
    const prefix = `${name}=`;
    for (const part of document.cookie.split('; ')) {
        if (part.startsWith(prefix)) return part.slice(prefix.length);
    }
    return null;
}

/** Согласие из cookie. Устаревшая версия или повреждённое значение = согласия нет. */
export function readConsent(): Consent | null {
    const raw = readCookie(CONSENT_COOKIE);
    if (!raw) return null;
    try {
        const parsed = JSON.parse(decodeURIComponent(raw)) as Partial<Consent>;
        if (typeof parsed.v !== 'number' || typeof parsed.analytics !== 'boolean') return null;
        if (parsed.v < CONSENT_VERSION) return null;
        return { v: parsed.v, analytics: parsed.analytics, ts: String(parsed.ts ?? '') };
    } catch {
        return null;
    }
}

function writeConsent(analytics: boolean): Consent {
    const consent: Consent = { v: CONSENT_VERSION, analytics, ts: new Date().toISOString() };
    if (typeof document !== 'undefined') {
        const secure = window.location.protocol === 'https:' ? '; Secure' : '';
        document.cookie = `${CONSENT_COOKIE}=${encodeURIComponent(JSON.stringify(consent))}; path=/; max-age=${MAX_AGE_SECONDS}; SameSite=Lax${secure}`;
    }
    return consent;
}

interface ConsentState {
    /** Выбор пользователя; null — ещё не выбирал (или версия устарела) */
    consent: Consent | null;
    /** Cookie прочитана на клиенте (до этого баннер не показываем, чтобы не мигал) */
    ready: boolean;
    /** Открыта модалка настроек */
    open: boolean;
    init: () => void;
    accept: () => void;
    rejectAll: () => void;
    save: (analytics: boolean) => void;
    openSettings: () => void;
    closeSettings: () => void;
}

export const useConsentStore = create<ConsentState>((set) => ({
    consent: null,
    ready: false,
    open: false,
    init: () => set({ consent: readConsent(), ready: true }),
    accept: () => set({ consent: writeConsent(true), ready: true, open: false }),
    rejectAll: () => set({ consent: writeConsent(false), ready: true, open: false }),
    save: (analytics) => set({ consent: writeConsent(analytics), ready: true, open: false }),
    openSettings: () => set({ open: true }),
    closeSettings: () => set({ open: false }),
}));
