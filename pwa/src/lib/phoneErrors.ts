import { apiErrorCode } from '@/lib/googleAuth';
import { formatDateShort } from '@/utils/format';

/** Текст ошибки по коду бэкенда (ТЗ-6, п. 5). `emailCode` — ошибка относится к коду из письма. */
export function phoneErrorText(err: unknown, opts: { emailCode?: boolean; twoCodes?: boolean } = {}): string {
    const { code, status, noResponse } = apiErrorCode(err);
    if (noResponse) return 'Нет соединения с сервером. Попробуйте ещё раз.';
    switch (code) {
        case 'PHONE_001': return 'Это ваш текущий номер';
        case 'PHONE_002': return 'Номер уже подтверждён';
        case 'PHONE_003': {
            const raw = (err as { response?: { data?: { message?: string } } })?.response?.data?.message;
            const date = raw && !Number.isNaN(new Date(raw).getTime()) ? ` после ${formatDateShort(raw)}` : ' позже';
            return `Сменить номер можно${date}. Срочно нужно — напишите в поддержку`;
        }
        case 'PHONE_004': return 'Код устарел, запросите новый';
        case 'PHONE_005': return opts.emailCode ? 'Введите код из письма' : 'Неверный пароль';
        case 'USER_003': return 'Телефон в формате +7 XXX XXX XX XX';
        case 'AUTH_006': return 'Номер уже используется другим аккаунтом. Если это ваш номер — напишите в поддержку';
        case 'SMS_001': return 'Код истёк, запросите новый';
        case 'SMS_002': return opts.twoCodes ? 'Неверный код. Проверьте код из SMS и код из письма' : 'Неверный код';
        case 'SMS_003': return 'Попытки закончились, запросите новый код';
        case 'SMS_004': return 'Не удалось отправить SMS, попробуйте позже';
        case 'SMS_005':
        case 'GENERAL_005': return 'Слишком много попыток, попробуйте позже';
        default:
            if (status === 429) return 'Слишком много попыток, попробуйте позже';
            return 'Не удалось выполнить действие. Попробуйте ещё раз';
    }
}
