'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { phoneApi } from '@/api/phone.api';
import { userKeys } from '@/hooks/useCurrentUser';
import { track } from '@/lib/analytics/analytics';
import { useAuthStore } from '@/store/auth';
import type { PhoneStatus } from '@/types/phone';

/** Ключ привязан к пользователю: кэш react-query не чистится при выходе, номер прошлого пользователя не должен мелькнуть */
export const phoneKeys = {
    status: (userId: string | undefined) => ['phone', 'status', userId ?? 'anon'] as const,
};

export function usePhoneStatus() {
    const userId = useAuthStore((s) => s.user?.id);
    return useQuery({ queryKey: phoneKeys.status(userId), queryFn: phoneApi.status, enabled: !!userId });
}

/** Общие действия после успешного подтверждения или смены: статус, профиль в сторе, кэш */
function useApplyStatus() {
    const qc = useQueryClient();
    const updateProfile = useAuthStore((s) => s.updateProfile);
    const userId = useAuthStore((s) => s.user?.id);
    return (status: PhoneStatus) => {
        qc.setQueryData(phoneKeys.status(userId), status);
        qc.invalidateQueries({ queryKey: userKeys.me });
        updateProfile({ phone: status.phone, isPhoneVerified: true });
    };
}

export function useSendVerifyCode() {
    return useMutation({ mutationFn: phoneApi.verify });
}

export function useConfirmVerify(source: 'profile' | 'onboarding') {
    const apply = useApplyStatus();
    return useMutation({
        mutationFn: phoneApi.verifyConfirm,
        onSuccess: (status) => {
            apply(status);
            track({ name: 'phone_verify', source });
        },
    });
}

export function useStartChange() {
    return useMutation({ mutationFn: phoneApi.change });
}

export function useConfirmChange() {
    const apply = useApplyStatus();
    return useMutation({
        mutationFn: phoneApi.changeConfirm,
        onSuccess: (status) => {
            apply(status);
            track({ name: 'phone_change' });
        },
    });
}
