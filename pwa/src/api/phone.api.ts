import apiClient, { ApiResponse } from '@/lib/api';
import type {
    PhoneChangeConfirmRequest, PhoneChangeRequest, PhoneCodeSent, PhoneConfirmRequest, PhoneStatus,
} from '@/types/phone';

const BASE = '/users/me/phone';

export const phoneApi = {
    status: async () => {
        const res = await apiClient.get<ApiResponse<PhoneStatus>>(BASE);
        return res.data.data;
    },

    /** SMS-код на текущий номер */
    verify: async () => {
        const res = await apiClient.post<ApiResponse<PhoneCodeSent>>(`${BASE}/verify`);
        return res.data.data;
    },

    verifyConfirm: async (data: PhoneConfirmRequest) => {
        const res = await apiClient.post<ApiResponse<PhoneStatus>>(`${BASE}/verify/confirm`, data);
        return res.data.data;
    },

    /** SMS-код на новый номер (и код на email для аккаунта без пароля) */
    change: async (data: PhoneChangeRequest) => {
        const res = await apiClient.post<ApiResponse<PhoneCodeSent>>(`${BASE}/change`, data);
        return res.data.data;
    },

    changeConfirm: async (data: PhoneChangeConfirmRequest) => {
        const res = await apiClient.post<ApiResponse<PhoneStatus>>(`${BASE}/change/confirm`, data);
        return res.data.data;
    },
};
