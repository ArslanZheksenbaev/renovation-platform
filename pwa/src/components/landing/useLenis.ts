'use client';

import { useEffect } from 'react';
import Lenis from 'lenis';
import 'lenis/dist/lenis.css';

/** Якоря лендинга, по которым скроллим сами (в том числе из шапки и ссылок вида /#how) */
const ANCHORS = ['#how', '#product', '#design'];

function headerOffset(): number {
    return document.querySelector('header')?.getBoundingClientRect().height ?? 0;
}

/**
 * Плавный скролл Lenis только на лендинге: создаётся при монтировании, уничтожается при уходе.
 * При prefers-reduced-motion Lenis выключен, а якоря идут через нативный scrollIntoView.
 */
export function useLenis() {
    useEffect(() => {
        const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
        const lenis = reduced ? null : new Lenis({ autoRaf: true });

        const onClick = (e: MouseEvent) => {
            if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
            const link = (e.target as Element | null)?.closest?.('a[href]') as HTMLAnchorElement | null;
            if (!link) return;
            const url = new URL(link.href, window.location.href);
            if (url.origin !== window.location.origin || url.pathname !== '/' || !ANCHORS.includes(url.hash)) return;
            const target = document.getElementById(url.hash.slice(1));
            if (!target) return;

            // preventDefault отменяет переход next/link, но его onClick (закрытие мобильного меню) всё равно сработает
            e.preventDefault();
            if (lenis) lenis.scrollTo(target, { offset: -headerOffset() });
            else target.scrollIntoView({ behavior: 'auto', block: 'start' });
            window.history.replaceState(null, '', url.hash);
        };

        document.addEventListener('click', onClick, true);
        return () => {
            document.removeEventListener('click', onClick, true);
            lenis?.destroy();
        };
    }, []);
}
