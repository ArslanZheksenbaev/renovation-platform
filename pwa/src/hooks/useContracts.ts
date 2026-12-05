'use client';

import { track } from '@/lib/analytics/analytics';
import { useAuthStore } from '@/store/auth';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { contractsApi } from '@/api/contracts.api';
import type { Contract, UpdateContractRequest } from '@/types/contract.types';

// ─── Query Keys ───────────────────────────────────────────────────────────────
export const contractKeys = {
    all: ['contracts'] as const,
    byOrder: (orderId: string) => [...contractKeys.all, 'order', orderId] as const,
    detail: (orderId: string, contractId: string) =>
        [...contractKeys.byOrder(orderId), contractId] as const,
    pdf: (orderId: string, contractId: string) =>
        [...contractKeys.detail(orderId, contractId), 'pdf'] as const,
    changes: (orderId: string, contractId: string) =>
        [...contractKeys.detail(orderId, contractId), 'changes'] as const,
};

// ─── Queries ──────────────────────────────────────────────────────────────────

/** Список договоров заказа */
export function useContracts(orderId: string | null) {
    return useQuery({
        queryKey: contractKeys.byOrder(orderId!),
        queryFn: () => contractsApi.list(orderId!),
        enabled: !!orderId,
        staleTime: 15_000,
        // PDF is being generated: poll until it is ready for signing
        refetchInterval: (query) =>
            query.state.data?.[0]?.status === 'READY_FOR_GENERATION' ? 5_000 : false,
    });
}

/** Один договор */
export function useContract(orderId: string | null, contractId: string | null) {
    return useQuery({
        queryKey: contractKeys.detail(orderId!, contractId!),
        queryFn: () => contractsApi.getById(orderId!, contractId!),
        enabled: !!orderId && !!contractId,
        staleTime: 10_000,
        // Poll every 5 sec while PDF is being generated
        refetchInterval: (query) => {
            const status = query.state.data?.status;
            return status === 'READY_FOR_GENERATION' ? 5_000 : false;
        },
    });
}

/** PDF URL */
export function useContractPdfUrl(orderId: string | null, contractId: string | null, version = '') {
    return useQuery({
        queryKey: [...contractKeys.pdf(orderId!, contractId!), version],
        queryFn: () => contractsApi.getPdfUrl(orderId!, contractId!),
        enabled: !!orderId && !!contractId,
        staleTime: 60_000,
    });
}

// ─── Mutations ────────────────────────────────────────────────────────────────

/** Создать черновик договора */
export function useCreateContract(orderId: string) {
    const qc = useQueryClient();
    return useMutation({
        mutationFn: () => contractsApi.createDraft(orderId),
        onSuccess: (contract) => {
            qc.invalidateQueries({ queryKey: contractKeys.byOrder(orderId) });
            qc.setQueryData(contractKeys.detail(orderId, contract.id), contract);
        },
    });
}

/** Кладёт свежий договор в кэш и перечитывает список и историю */
function useContractCache(orderId: string, contractId: string) {
    const qc = useQueryClient();
    return (contract?: Contract) => {
        if (contract) qc.setQueryData(contractKeys.detail(orderId, contractId), contract);
        qc.invalidateQueries({ queryKey: contractKeys.byOrder(orderId) });
        qc.invalidateQueries({ queryKey: contractKeys.changes(orderId, contractId) });
    };
}

/** История договора */
export function useContractChanges(orderId: string | null, contractId: string | null) {
    return useQuery({
        queryKey: contractKeys.changes(orderId!, contractId!),
        queryFn: () => contractsApi.changes(orderId!, contractId!),
        enabled: !!orderId && !!contractId,
        staleTime: 10_000,
    });
}

/** Правка договора */
export function useUpdateContract(orderId: string, contractId: string) {
    const refresh = useContractCache(orderId, contractId);
    return useMutation({
        mutationFn: (data: UpdateContractRequest) => contractsApi.update(orderId, contractId, data),
        onSuccess: (contract) => refresh(contract),
        // 409: the other party changed the contract meanwhile, reload it
        onError: () => refresh(),
    });
}

/** Согласовать текущую ревизию */
export function useApproveContract(orderId: string, contractId: string) {
    const refresh = useContractCache(orderId, contractId);
    return useMutation({
        mutationFn: (revision: number) => contractsApi.approve(orderId, contractId, revision),
        onSuccess: (contract) => refresh(contract),
        onError: () => refresh(),
    });
}

/** Вернуть на доработку */
export function useReopenContract(orderId: string, contractId: string) {
    const refresh = useContractCache(orderId, contractId);
    return useMutation({
        mutationFn: (reason: string) => contractsApi.reopen(orderId, contractId, reason),
        onSuccess: (contract) => refresh(contract),
    });
}

/** Запросить SMS-код */
export function useRequestSignature(orderId: string, contractId: string) {
    return useMutation({
        mutationFn: () => contractsApi.requestSignature(orderId, contractId),
    });
}

/** Верифицировать SMS-код и подписать */
export function useVerifySignature(orderId: string, contractId: string) {
    const qc = useQueryClient();
    return useMutation({
        mutationFn: (smsCode: string) =>
            contractsApi.verifySignature(orderId, contractId, smsCode),
        onSuccess: (contract) => {
            const { user, updateProfile } = useAuthStore.getState();
            const role = user?.role;
            // Успешная подпись подтверждает телефон на стороне бэкенда
            if (user && user.isPhoneVerified !== true) {
                track({ name: 'phone_verify', source: 'contract' });
                updateProfile({ isPhoneVerified: true });
            }
            if (role === 'CUSTOMER' || role === 'BRIGADE') {
                track({ name: 'contract_sign', party: role === 'BRIGADE' ? 'brigade' : 'customer' });
            }
            qc.setQueryData(contractKeys.detail(orderId, contractId), contract);
            qc.invalidateQueries({ queryKey: contractKeys.byOrder(orderId) });
            qc.invalidateQueries({ queryKey: contractKeys.changes(orderId, contractId) });
        },
    });
}
