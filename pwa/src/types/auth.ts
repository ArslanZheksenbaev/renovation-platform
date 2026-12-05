export type UserRole = 'CUSTOMER' | 'BRIGADE' | 'ADMIN';

export interface User {
    id: string;
    email: string;
    phone: string;
    role: UserRole;
    fullName: string;
    city?: string;
    iin?: string;
    avatarUrl?: string;
    isActive: boolean;
    isEmailVerified: boolean;
    isPhoneVerified?: boolean;
    hasPassword?: boolean;
    googleLinked?: boolean;
    createdAt: string;
    updatedAt: string;
}

export interface AuthTokens {
    accessToken: string;
    refreshToken: string;
    expiresIn: number;
}

export interface LoginRequest {
    email: string;
    password: string;
}

export interface RegisterRequest {
    email: string;
    phone: string;
    password: string;
    fullName: string;
    role: UserRole;
    city?: string;
}

export interface LoginResponse {
    user: User;
    tokens: AuthTokens;
}

export interface AuthProviders {
    google: { enabled: boolean; clientId: string | null; mode: 'google' | 'stub' };
}

export interface GoogleCodeRequest {
    code: string;
    codeVerifier: string;
    redirectUri: string;
    nonce: string;
}

export interface GoogleAuthResult {
    status: 'AUTHENTICATED' | 'PROFILE_REQUIRED';
    accessToken: string | null;
    refreshToken: string | null;
    user: User | null;
    signupTicket: string | null;
    prefill: { email: string; fullName: string } | null;
    /** Автопривязка к аккаунту с неподтверждённым email: пользователь должен проверить телефон и данные профиля */
    profileReviewRequired?: boolean;
}

export interface GoogleCompleteRequest {
    signupTicket: string;
    role: UserRole;
    phone: string;
    fullName: string;
    city: string;
    acceptTerms: true;
}

export interface GoogleStatus {
    linked: boolean;
    email: string | null;
    linkedAt: string | null;
    hasPassword: boolean;
}
