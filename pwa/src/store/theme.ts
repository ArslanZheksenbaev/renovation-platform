import { create } from 'zustand';

export type ThemeMode = 'light' | 'dark' | 'system';

const THEME_KEY = 'theme';

function resolve(mode: ThemeMode): 'light' | 'dark' {
    if (mode !== 'system') return mode;
    if (typeof window === 'undefined') return 'light';
    return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
}

function apply(mode: ThemeMode) {
    if (typeof document === 'undefined') return;
    document.documentElement.dataset.theme = resolve(mode);
}

interface ThemeState {
    mode: ThemeMode;
    setMode: (mode: ThemeMode) => void;
    restore: () => void;
}

/** Тема оформления: «Светлая / Тёмная / Системная» из настроек, хранится в localStorage */
export const useThemeStore = create<ThemeState>((set) => ({
    mode: 'light',
    setMode: (mode) => {
        if (typeof window !== 'undefined') localStorage.setItem(THEME_KEY, mode);
        apply(mode);
        set({ mode });
    },
    restore: () => {
        if (typeof window === 'undefined') return;
        const saved = (localStorage.getItem(THEME_KEY) as ThemeMode | null) ?? 'light';
        apply(saved);
        set({ mode: saved });
        window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', () => {
            if ((localStorage.getItem(THEME_KEY) ?? 'light') === 'system') apply('system');
        });
    },
}));

/** Inline-скрипт для <head>: ставит тему до первой отрисовки, без вспышки светлой темы */
export const THEME_BOOTSTRAP_SCRIPT = `(function(){try{var m=localStorage.getItem('${THEME_KEY}')||'light';var d=m==='dark'||(m==='system'&&window.matchMedia('(prefers-color-scheme: dark)').matches);document.documentElement.dataset.theme=d?'dark':'light';}catch(e){}})();`;
