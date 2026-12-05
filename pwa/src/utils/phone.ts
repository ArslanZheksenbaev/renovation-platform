/** +7 707 123 45 67 → +77071234567 */
export function normalizePhone(v: string): string {
    const digits = v.replace(/\D/g, '');
    if (!digits) return '';
    const local = digits.startsWith('8') ? '7' + digits.slice(1) : digits;
    return '+' + local.slice(0, 11);
}

export function formatPhoneInput(v: string): string {
    const d = normalizePhone(v).slice(1); // 7XXXXXXXXXX
    if (!d) return '';
    const parts = [d.slice(0, 1), d.slice(1, 4), d.slice(4, 7), d.slice(7, 9), d.slice(9, 11)].filter(Boolean);
    return '+' + parts.join(' ');
}
