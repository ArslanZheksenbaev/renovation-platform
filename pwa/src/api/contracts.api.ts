import apiClient, { ApiResponse } from '@/lib/api';
import type {
    Contract,
    ContractChange,
    PdfUrlResponse,
    UpdateContractRequest,
} from '@/types/contract.types';

const BASE = (orderId: string) => `/orders/${orderId}/contracts`;

export const contractsApi = {
    /** Создать черновик договора для заказа */
    createDraft: async (orderId: string): Promise<Contract> => {
        const res = await apiClient.post<ApiResponse<Contract>>(BASE(orderId));
        return res.data.data;
    },

    /** Получить список договоров заказа */
    list: async (orderId: string): Promise<Contract[]> => {
        const res = await apiClient.get<ApiResponse<Contract[]>>(BASE(orderId));
        return res.data.data;
    },

    /** Получить один договор */
    getById: async (orderId: string, contractId: string): Promise<Contract> => {
        const res = await apiClient.get<ApiResponse<Contract>>(`${BASE(orderId)}/${contractId}`);
        return res.data.data;
    },

    /** Правка черновика: свои реквизиты и общие условия. Сбрасывает согласия сторон */
    update: async (orderId: string, contractId: string, data: UpdateContractRequest): Promise<Contract> => {
        const res = await apiClient.patch<ApiResponse<Contract>>(`${BASE(orderId)}/${contractId}`, data);
        return res.data.data;
    },

    /** Согласовать текущую ревизию */
    approve: async (orderId: string, contractId: string, revision: number): Promise<Contract> => {
        const res = await apiClient.post<ApiResponse<Contract>>(`${BASE(orderId)}/${contractId}/approve`, { revision });
        return res.data.data;
    },

    /** Вернуть на доработку (до полной подписи) */
    reopen: async (orderId: string, contractId: string, reason: string): Promise<Contract> => {
        const res = await apiClient.post<ApiResponse<Contract>>(`${BASE(orderId)}/${contractId}/reopen`, { reason });
        return res.data.data;
    },

    /** История договора */
    changes: async (orderId: string, contractId: string): Promise<ContractChange[]> => {
        const res = await apiClient.get<ApiResponse<ContractChange[]>>(`${BASE(orderId)}/${contractId}/changes`);
        return res.data.data;
    },

    /** Запросить SMS-код для подписания */
    requestSignature: async (orderId: string, contractId: string): Promise<{ message: string }> => {
        const res = await apiClient.post<ApiResponse<{ message: string }>>(
            `${BASE(orderId)}/${contractId}/sign/request`,
        );
        return res.data.data;
    },

    /** Подтвердить SMS-код и подписать договор */
    verifySignature: async (
        orderId: string,
        contractId: string,
        smsCode: string,
    ): Promise<Contract> => {
        const res = await apiClient.post<ApiResponse<Contract>>(
            `${BASE(orderId)}/${contractId}/sign/verify`,
            { smsCode },
        );
        return res.data.data;
    },

    /** Получить presigned URL для скачивания PDF */
    getPdfUrl: async (orderId: string, contractId: string): Promise<string> => {
        const res = await apiClient.get<ApiResponse<PdfUrlResponse>>(
            `${BASE(orderId)}/${contractId}/pdf`,
        );
        return res.data.data.pdfUrl;
    },
};
