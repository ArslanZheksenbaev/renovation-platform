import apiClient, { ApiResponse } from '@/lib/api';
import type {
    CriteriaTemplate,
    CriterionInput,
    CriterionReview,
    Milestone,
    MilestoneCriterion,
    MilestoneEvent,
    OpenDisputeRequest,
} from '@/types/order.types';

export const milestonesApi = {
    /** Получить все этапы заказа */
    getByOrder: async (orderId: string) => {
        const res = await apiClient.get<ApiResponse<Milestone[]>>(
            `/orders/${orderId}/milestones`,
        );
        return res.data.data;
    },

    /** Получить один этап */
    getById: async (orderId: string, milestoneId: string) => {
        const res = await apiClient.get<ApiResponse<Milestone>>(
            `/orders/${orderId}/milestones/${milestoneId}`,
        );
        return res.data.data;
    },

    /** Бригада сдаёт этап (submit) */
    submit: async (orderId: string, milestoneId: string) => {
        const res = await apiClient.post<ApiResponse<Milestone>>(
            `/orders/${orderId}/milestones/${milestoneId}/submit`,
        );
        return res.data.data;
    },

    /** Заказчик подтверждает этап */
    confirm: async (orderId: string, milestoneId: string) => {
        const res = await apiClient.post<ApiResponse<Milestone>>(
            `/orders/${orderId}/milestones/${milestoneId}/confirm`,
        );
        return res.data.data;
    },

    /** Заказчик открывает спор по этапу */
    openDispute: async (orderId: string, milestoneId: string, data: OpenDisputeRequest) => {
        const res = await apiClient.post<ApiResponse<Milestone>>(
            `/orders/${orderId}/milestones/${milestoneId}/dispute`,
            data,
        );
        return res.data.data;
    },

    /** Заказчик проверяет каждый критерий: все MET → этап принят, хоть один NOT_MET → доработка */
    review: async (orderId: string, milestoneId: string, results: CriterionReview[]) => {
        const res = await apiClient.post<ApiResponse<Milestone>>(
            `/orders/${orderId}/milestones/${milestoneId}/review`,
            { results },
        );
        return res.data.data;
    },

    getCriteria: async (orderId: string, milestoneId: string) => {
        const res = await apiClient.get<ApiResponse<MilestoneCriterion[]>>(
            `/orders/${orderId}/milestones/${milestoneId}/criteria`,
        );
        return res.data.data;
    },

    /** Заказчик заменяет критерии (до подписания договора) */
    replaceCriteria: async (orderId: string, milestoneId: string, criteria: CriterionInput[]) => {
        const res = await apiClient.put<ApiResponse<MilestoneCriterion[]>>(
            `/orders/${orderId}/milestones/${milestoneId}/criteria`,
            criteria,
        );
        return res.data.data;
    },

    /** Бригада предлагает правку критерия (criterionId) или новый критерий */
    proposeCriterion: async (
        orderId: string,
        milestoneId: string,
        data: { criterionId?: string; text: string; photoRequired?: boolean },
    ) => {
        const res = await apiClient.post<ApiResponse<MilestoneCriterion>>(
            `/orders/${orderId}/milestones/${milestoneId}/criteria/proposals`,
            data,
        );
        return res.data.data;
    },

    acceptProposal: async (orderId: string, milestoneId: string, criterionId: string) => {
        const res = await apiClient.post<ApiResponse<MilestoneCriterion>>(
            `/orders/${orderId}/milestones/${milestoneId}/criteria/${criterionId}/accept`,
        );
        return res.data.data;
    },

    rejectProposal: async (orderId: string, milestoneId: string, criterionId: string) => {
        await apiClient.post(`/orders/${orderId}/milestones/${milestoneId}/criteria/${criterionId}/reject`);
    },

    /** Журнал этапа (только чтение) */
    getEvents: async (orderId: string, milestoneId: string) => {
        const res = await apiClient.get<ApiResponse<MilestoneEvent[]>>(
            `/orders/${orderId}/milestones/${milestoneId}/events`,
        );
        return res.data.data;
    },

    getCriteriaTemplates: async () => {
        const res = await apiClient.get<ApiResponse<CriteriaTemplate[]>>('/criteria-templates');
        return res.data.data;
    },

    /** Загрузить фото к этапу; criterionId — фото подтверждает конкретный критерий */
    uploadMedia: async (orderId: string, milestoneId: string, files: File[], criterionId?: string) => {
        const formData = new FormData();
        // Бэкенд ждет параметр 'files'
        files.forEach((f) => formData.append('files', f));
        if (criterionId) formData.append('criterionId', criterionId);

        const res = await apiClient.post<ApiResponse<Milestone>>(
            `/orders/${orderId}/milestones/${milestoneId}/media`,
            formData,
            { headers: { 'Content-Type': 'multipart/form-data' } },
        );
        return res.data.data;
    },
};
