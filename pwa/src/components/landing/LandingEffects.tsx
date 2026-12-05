'use client';

import { useLenis } from './useLenis';

/** Клиентские эффекты страницы (Lenis); ничего не рисует */
export function LandingEffects() {
    useLenis();
    return null;
}
