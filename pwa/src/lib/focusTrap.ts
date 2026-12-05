const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

function focusable(root: HTMLElement): HTMLElement[] {
    return Array.from(root.querySelectorAll<HTMLElement>(FOCUSABLE)).filter((el) => el.offsetParent !== null || el === document.activeElement);
}

/** Переносит фокус в диалог; возвращает функцию, которая вернёт фокус на прежний элемент */
export function focusInitial(root: HTMLElement | null): () => void {
    const prev = document.activeElement as HTMLElement | null;
    if (root) (focusable(root)[0] ?? root).focus();
    return () => prev?.focus?.();
}

/** Фокус-ловушка: Tab / Shift+Tab ходят по кругу внутри диалога */
export function trapFocus(e: KeyboardEvent, root: HTMLElement | null): void {
    if (!root) return;
    const items = focusable(root);
    if (items.length === 0) {
        e.preventDefault();
        root.focus();
        return;
    }
    const first = items[0];
    const last = items[items.length - 1];
    const active = document.activeElement;
    if (e.shiftKey && (active === first || !root.contains(active))) {
        e.preventDefault();
        last.focus();
    } else if (!e.shiftKey && (active === last || !root.contains(active))) {
        e.preventDefault();
        first.focus();
    }
}
