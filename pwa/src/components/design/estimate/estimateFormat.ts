import { apiErrorCode } from '@/lib/googleAuth';
import type { Estimate, EstimateUnit } from '@/types/estimate.types';

export const UNIT_LABELS: Record<EstimateUnit, string> = { M2: 'м²', M: 'пог. м', PCS: 'шт', L: 'л', KG: 'кг' };

const nf = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 2 });
const nfInt = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 0 });

export const fmtNum = (n: number) => nf.format(n);
export const fmtMoney = (n: number | null | undefined) => (n == null ? '—' : `${nfInt.format(n)} ₸`);
export const fmtMln = (n: number) => `${new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 2 }).format(n / 1_000_000)}`;
export const unitLabel = (u: EstimateUnit) => UNIT_LABELS[u] ?? u;

export const CATEGORY_COLORS: Record<string, string> = {
    FLOOR: '#1E3A5F',
    WALLS: '#2E5A9C',
    CEILING: '#6B8FC7',
    BASEBOARD: '#E8A33D',
    LIGHTING: '#8A9BB0',
};

/** Текст списка покупок: только материалы, по категориям */
export function shoppingList(e: Estimate): string {
    const blocks: string[] = [];
    for (const c of e.categories) {
        const rows = c.lines.filter((l) => l.kind === 'MATERIAL');
        if (!rows.length) continue;
        blocks.push([`${c.categoryName}:`, ...rows.map((l) => `${l.name} — ${fmtNum(l.quantity)} ${unitLabel(l.unit)}`)].join('\n'));
    }
    return blocks.join('\n\n');
}

/** Ошибка сметы → русский текст (сырой message бэкенда не показываем) */
export function estimateErrorText(err: unknown, fallback = 'Не удалось рассчитать смету. Попробуйте ещё раз'): string {
    const { code, status, noResponse } = apiErrorCode(err);
    if (noResponse) return 'Нет соединения с сервером. Попробуйте ещё раз.';
    switch (code) {
        case 'ESTIMATE_001': return 'Смету можно рассчитать только для готового дизайна';
        case 'ESTIMATE_002': return 'Проверьте параметры сметы';
        case 'ESTIMATE_003': return 'Смета была изменена в другом окне, обновили данные';
        case 'ESTIMATE_010': {
            // детали по категориям импорта: { laminate: "min <= median <= max ..." }
            const details = (err as { response?: { data?: { details?: Record<string, unknown> } } })?.response?.data?.details;
            const list = details && typeof details === 'object'
                ? Object.entries(details).map(([k, v]) => `${k}: ${String(v)}`).join('; ')
                : '';
            return list ? `Неверный файл или значения: ${list}` : 'Неверный файл или значения. Проверьте данные и попробуйте ещё раз';
        }
        case 'CONCURRENT_MODIFICATION': return 'Смета была изменена в другом окне, обновили данные';
        case 'ESTIMATE_012': return 'Этот прогон парсера уже импортирован';
        case 'DESIGN_404': return 'Дизайн не найден';
    }
    if (status === 429) return 'Слишком много запросов, попробуйте позже';
    if (status === 403) return 'Недостаточно прав';
    return fallback;
}
