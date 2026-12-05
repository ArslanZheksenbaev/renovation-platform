import { CHAT_ALLOWED_TYPES, CHAT_MAX_FILE_BYTES, CHAT_MAX_FILES } from '@/types/chat.types';
import { formatDateShort } from '@/utils/format';

const CHAT_ERRORS: Record<string, string> = {
    CHAT_001: 'Переписка появится, когда бригада будет назначена.',
    CHAT_002: 'Заказ отменён — переписка доступна только для чтения.',
};

/** Текст ошибки API по code; сырые английские сообщения не показываем */
export function chatErrorMessage(err: unknown, fallback = 'Не удалось выполнить действие. Попробуйте ещё раз.'): string {
    const e = err as { response?: { status?: number; data?: { code?: string; message?: string } }; code?: string };
    const code = e?.response?.data?.code;
    if (code && CHAT_ERRORS[code]) return CHAT_ERRORS[code];
    const message = e?.response?.data?.message;
    // Сообщения CHAT_003 и лимитера приходят на русском
    if (message && /[а-яё]/i.test(message)) return message;
    if (e?.response?.status === 429) return 'Слишком много сообщений. Подождите минуту.';
    if (e?.response?.status === 403) return 'Нет доступа к переписке.';
    if (!e?.response) return 'Нет соединения с сервером. Проверьте интернет и повторите.';
    return fallback;
}

/** Проверка выбранных фото на клиенте; возвращает текст ошибки или null */
export function validateChatFiles(current: File[], incoming: File[]): string | null {
    if (current.length + incoming.length > CHAT_MAX_FILES) return `Можно прикрепить не более ${CHAT_MAX_FILES} фото.`;
    for (const f of incoming) {
        if (!CHAT_ALLOWED_TYPES.includes(f.type)) return `Файл «${f.name}» не подходит: допустимы JPG, PNG и WebP.`;
        if (f.size > CHAT_MAX_FILE_BYTES) return `Файл «${f.name}» больше 10 МБ.`;
    }
    return null;
}

export function messageTime(iso: string): string {
    return new Intl.DateTimeFormat('ru-RU', { hour: '2-digit', minute: '2-digit' }).format(new Date(iso));
}

export function dayKey(iso: string): string {
    const d = new Date(iso);
    return `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
}

export function dayLabel(iso: string): string {
    const d = new Date(iso);
    if (d.toDateString() === new Date().toDateString()) return 'Сегодня';
    if (d.toDateString() === new Date(Date.now() - 86_400_000).toDateString()) return 'Вчера';
    return formatDateShort(iso);
}

export const ROLE_LABELS = { CUSTOMER: 'Заказчик', BRIGADE: 'Бригада' } as const;
