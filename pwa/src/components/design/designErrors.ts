import { apiErrorCode } from '@/lib/googleAuth';
import { DESIGN_ERROR_TEXTS, type DesignErrorCode } from '@/types/design.types';

export type DesignField = 'photo' | 'dimensions' | 'prompt';
export type DesignApiFailure =
    | { kind: 'paywall' }
    | { kind: 'message'; text: string; field?: DesignField };

const PHOTO_REASONS: Record<string, string> = {
    type: 'Фото должно быть JPEG, PNG или WebP',
    size: 'Фото больше 15 МБ',
    resolution: 'Фото слишком маленькое: короткая сторона должна быть не меньше 512 px',
    unreadable: 'Не удалось прочитать фото',
};

/** Ошибка раздела «Дизайн» → paywall или русский текст (сырой message бэкенда не показываем) */
export function designFailure(err: unknown, fallback = 'Не удалось выполнить действие. Попробуйте ещё раз'): DesignApiFailure {
    const { code, status, noResponse } = apiErrorCode(err);
    if (noResponse) return { kind: 'message', text: 'Нет соединения с сервером. Попробуйте ещё раз.' };
    if (status === 402 || code === 'DESIGN_002') return { kind: 'paywall' };
    if (code === 'DESIGN_003') {
        const details = (err as { response?: { data?: { details?: { field?: string; reason?: string } } } })?.response?.data?.details;
        switch (details?.field) {
            case 'photo':
                return { kind: 'message', field: 'photo', text: PHOTO_REASONS[details.reason ?? ''] ?? 'Не удалось принять фото' };
            case 'dimensions':
                return { kind: 'message', field: 'dimensions', text: 'Проверьте размеры комнаты: длина и ширина 1–30 м, высота 2–6 м, не больше двух знаков после запятой' };
            case 'prompt':
                return { kind: 'message', field: 'prompt', text: 'Пожелания — не больше 500 символов' };
            default:
                return { kind: 'message', text: 'Проверьте введённые данные' };
        }
    }
    if (code === 'DESIGN_004') return { kind: 'message', text: 'Выбранный стиль или тип комнаты недоступен, обновите страницу' };
    if (code === 'DESIGN_005') return { kind: 'message', text: 'Дождитесь завершения текущей генерации' };
    if (code === 'DESIGN_006') return { kind: 'message', text: 'Нельзя удалить генерацию, пока она в работе' };
    if (code === 'DESIGN_007') return { kind: 'message', text: 'Пользователь не найден или не является заказчиком' };
    if (code === 'DESIGN_404' || status === 404) return { kind: 'message', text: 'Генерация не найдена' };
    if (status === 429) return { kind: 'message', text: 'Слишком много запросов, попробуйте позже' };
    if (status === 400) return { kind: 'message', text: 'Проверьте введённые данные' };
    return { kind: 'message', text: fallback };
}

export function designErrorText(code: DesignErrorCode | null | undefined): string {
    return (code && DESIGN_ERROR_TEXTS[code]) || DESIGN_ERROR_TEXTS.INTERNAL;
}
