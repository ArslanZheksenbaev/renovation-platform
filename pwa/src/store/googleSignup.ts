import { create } from 'zustand';
import type { UserRole } from '@/types/auth';

/** Тикет дозаполнения профиля после Google. Только в памяти: не в URL, не в localStorage. */
interface GoogleSignupState {
    signupTicket: string | null;
    prefill: { email: string; fullName: string } | null;
    role: UserRole | null;
    set: (v: { signupTicket: string; prefill: { email: string; fullName: string } | null; role: UserRole | null }) => void;
    clear: () => void;
}

export const useGoogleSignupStore = create<GoogleSignupState>((set) => ({
    signupTicket: null,
    prefill: null,
    role: null,
    set: (v) => set(v),
    clear: () => set({ signupTicket: null, prefill: null, role: null }),
}));
