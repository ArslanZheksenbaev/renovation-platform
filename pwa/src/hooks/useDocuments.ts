'use client';

import { useMutation, useQuery } from '@tanstack/react-query';
import { documentsApi } from '@/api/documents.api';

export const documentKeys = {
    acts: (orderId: string) => ['documents', 'acts', orderId] as const,
};

/** Акты заказа */
export function useOrderActs(orderId: string | null, enabled = true) {
    return useQuery({
        queryKey: documentKeys.acts(orderId!),
        queryFn: () => documentsApi.listActs(orderId!),
        enabled: !!orderId && enabled,
        staleTime: 30_000,
    });
}

/**
 * Открыть PDF акта. Окно открывается сразу по клику (иначе браузер заблокирует всплывающее окно),
 * ссылка подставляется, когда придёт ответ.
 */
export function useOpenAct(orderId: string) {
    const mutation = useMutation({
        mutationFn: async ({ milestoneId, target }: { milestoneId: string; target: Window | null }) => {
            try {
                const url = await documentsApi.getActPdfUrl(orderId, milestoneId);
                if (!url) throw new Error('Акт ещё формируется, попробуйте через минуту');
                if (target) target.location.href = url;
                else window.location.href = url;
            } catch (e) {
                target?.close();
                throw e;
            }
        },
    });
    const open = (milestoneId: string) => {
        const target = window.open('about:blank', '_blank');
        if (target) target.opener = null;
        mutation.mutate({ milestoneId, target });
    };
    return { ...mutation, open };
}

/** Скачать пакет документов (ZIP) */
export function useDownloadPackage(orderId: string) {
    return useMutation({ mutationFn: () => documentsApi.downloadPackage(orderId) });
}
