/**
 * Сумма в тенге: 1250000 → "1 250 000 ₸" (пробел-разделитель, знак в конце)
 */
export function formatPrice(amount: number | null | undefined): string {
    if (amount == null || Number.isNaN(amount)) return '—';
    return `${new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 0 }).format(amount)} ₸`;
}

/** Дата по дизайн-системе: "24.11.2026" */
export function formatDate(dateStr: string): string {
    return formatDateShort(dateStr);
}

/** Дата: "24.11.2026" */
export function formatDateShort(dateStr: string): string {
    return new Intl.DateTimeFormat('ru-RU', {
        day: '2-digit',
        month: '2-digit',
        year: 'numeric',
    }).format(new Date(dateStr));
}

/** Дата и время: "24.11.2026, 14:20" */
export function formatDateTime(dateStr: string): string {
    return new Intl.DateTimeFormat('ru-RU', {
        day: '2-digit',
        month: '2-digit',
        year: 'numeric',
        hour: '2-digit',
        minute: '2-digit',
    }).format(new Date(dateStr));
}

/**
 * Сколько осталось до даты: "31 ч 12 мин", "5 дн. 3 ч"; null, если срок прошёл.
 */
export function formatCountdown(dateStr: string | null | undefined, now = Date.now()): string | null {
    if (!dateStr) return null;
    const ms = new Date(dateStr).getTime() - now;
    if (ms <= 0) return null;
    const totalMin = Math.floor(ms / 60_000);
    const days = Math.floor(totalMin / 1440);
    const hours = Math.floor((totalMin % 1440) / 60);
    const minutes = totalMin % 60;
    if (days >= 2) return `${days} дн. ${hours} ч`;
    if (days === 1 || hours > 0) return `${days * 24 + hours} ч ${minutes} мин`;
    return `${minutes} мин`;
}

/**
 * Относительное время: "5 минут назад", "2 часа назад"
 */
export function formatRelativeTime(dateStr: string): string {
    const diff = Date.now() - new Date(dateStr).getTime();
    const minutes = Math.floor(diff / 60_000);
    const hours = Math.floor(diff / 3_600_000);
    const days = Math.floor(diff / 86_400_000);

    if (minutes < 1) return 'только что';
    if (minutes < 60) return `${minutes} мин назад`;
    if (hours < 24) return `${hours} ч назад`;
    if (days < 7) return `${days} д назад`;
    return formatDateShort(dateStr);
}

/** Телефон: +77071234567 → "+7 707 123 45 67" */
export function formatPhone(phone: string): string {
    const d = phone.replace(/\D/g, '');
    const m = d.match(/^[78]?(\d{3})(\d{3})(\d{2})(\d{2})$/);
    return m ? `+7 ${m[1]} ${m[2]} ${m[3]} ${m[4]}` : phone;
}

/** Маска телефона для документов: "+7 707 *** ** 67" */
export function maskPhone(phone: string): string {
    const d = phone.replace(/\D/g, '');
    const m = d.match(/^[78]?(\d{3})\d{3}\d{2}(\d{2})$/);
    return m ? `+7 ${m[1]} *** ** ${m[2]}` : phone;
}

/**
 * Инициалы из полного имени: "Иван Иванов" → "ИИ"
 */
export function getInitials(fullName: string): string {
    return fullName
        .split(' ')
        .slice(0, 2)
        .map((n) => n[0]?.toUpperCase() ?? '')
        .join('');
}

// ─── Маппинг статусов заказа ──────────────────────────────────────────────────
export const ORDER_STATUS_LABELS: Record<string, string> = {
    DRAFT: 'Черновик',
    PUBLISHED: 'Опубликован',
    PENDING_BRIGADE: 'Ждёт бригаду',
    ACTIVE: 'Активен',
    IN_PROGRESS: 'В работе',
    DISPUTED: 'Спор',
    COMPLETED: 'Завершён',
    CANCELLED: 'Отменён',
};

export const MILESTONE_STATUS_LABELS: Record<string, string> = {
    PENDING: 'Ожидает',
    SUBMITTED: 'На проверке',
    CONFIRMED: 'Принят',
    DISPUTED: 'Спор',
    REWORK: 'На доработке',
};

/** Размер файла: 35 КБ, 1,4 МБ (мелкие файлы не округляются до «0.0 МБ») */
export function formatFileSize(bytes: number): string {
    if (bytes < 1024) return `${bytes} Б`;
    if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} КБ`;
    return `${(bytes / 1024 / 1024).toLocaleString('ru-RU', { maximumFractionDigits: 1 })} МБ`;
}

/** Русское склонение по числу: plural(1, 'отзыв', 'отзыва', 'отзывов') → «1 отзыв» */
export function plural(n: number, one: string, few: string, many: string): string {
    const m10 = n % 10;
    const m100 = n % 100;
    const word = m10 === 1 && m100 !== 11 ? one : m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14) ? few : many;
    return `${n} ${word}`;
}
