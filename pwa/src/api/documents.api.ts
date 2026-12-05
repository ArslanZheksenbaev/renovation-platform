import apiClient, { ApiResponse } from '@/lib/api';
import type { MilestoneAct } from '@/types/document.types';

const BASE = (orderId: string) => `/orders/${orderId}`;

/** Error responses of blob requests arrive as Blob: read the JSON message out of it */
async function blobErrorMessage(error: unknown): Promise<string> {
    const e = error as { response?: { data?: unknown; status?: number }; message?: string };
    const data = e.response?.data;
    if (data instanceof Blob) {
        try {
            const json = JSON.parse(await data.text()) as { message?: string };
            if (json.message) return json.message;
        } catch {
            // not JSON
        }
    }
    return e.message ?? 'Не удалось скачать пакет документов';
}

export const documentsApi = {
    /** Акты по принятым этапам */
    listActs: async (orderId: string): Promise<MilestoneAct[]> => {
        const res = await apiClient.get<ApiResponse<MilestoneAct[]>>(`${BASE(orderId)}/documents/acts`);
        return res.data.data;
    },

    /** Ссылка на PDF акта. 202 — акт ещё формируется */
    getActPdfUrl: async (orderId: string, milestoneId: string): Promise<string | null> => {
        const res = await apiClient.get<ApiResponse<{ pdfUrl: string }>>(
            `${BASE(orderId)}/documents/acts/${milestoneId}/pdf`,
        );
        return res.status === 202 ? null : res.data.data.pdfUrl;
    },

    /** ZIP-пакет: скачиваем с токеном и сохраняем через ссылку на Blob */
    downloadPackage: async (orderId: string): Promise<void> => {
        try {
            const res = await apiClient.get<Blob>(`${BASE(orderId)}/documents.zip`, {
                responseType: 'blob',
                timeout: 5 * 60_000,
            });
            if (res.status === 202) {
                throw new Error('Подписанная копия договора ещё формируется, попробуйте через минуту');
            }
            const disposition = String(res.headers['content-disposition'] ?? '');
            const match = /filename\*=UTF-8''([^;]+)/.exec(disposition) ?? /filename="([^"]+)"/.exec(disposition);
            const fileName = match ? decodeURIComponent(match[1]) : `documents-${orderId}.zip`;

            const url = URL.createObjectURL(res.data);
            const a = document.createElement('a');
            a.href = url;
            a.download = fileName;
            document.body.appendChild(a);
            a.click();
            a.remove();
            setTimeout(() => URL.revokeObjectURL(url), 10_000);
        } catch (error) {
            if (error instanceof Error && !(error as { response?: unknown }).response) throw error;
            throw new Error(await blobErrorMessage(error));
        }
    },
};
