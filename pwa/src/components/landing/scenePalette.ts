import * as THREE from 'three';

/** Цвета сцены берутся только из CSS-переменных темы (никаких hex в коде) */
const VARS = {
    border: '--border',
    divider: '--divider',
    textMuted: '--text-muted',
    surface: '--surface',
    surfaceMuted: '--surface-muted',
    primary: '--primary',
    primaryLight: '--primary-light',
    primaryDark: '--primary-dark',
    accent: '--accent',
    accentLight: '--accent-light',
} as const;

type ColorKey = keyof typeof VARS;

export type Palette = Record<ColorKey, THREE.Color> & { dark: boolean };

/** Читает палитру из :root; если передан target — обновляет его на месте */
export function readPalette(target?: Palette): Palette {
    const root = document.documentElement;
    const css = getComputedStyle(root);
    const pal =
        target ??
        ({
            ...(Object.fromEntries(Object.keys(VARS).map((k) => [k, new THREE.Color()])) as Record<ColorKey, THREE.Color>),
            dark: false,
        } as Palette);
    (Object.keys(VARS) as ColorKey[]).forEach((key) => {
        const value = css.getPropertyValue(VARS[key]).trim();
        if (value) pal[key].set(value);
    });
    pal.dark = root.getAttribute('data-theme') === 'dark';
    return pal;
}
