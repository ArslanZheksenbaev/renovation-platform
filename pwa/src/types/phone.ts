export interface PhoneStatus {
    phone: string;
    verified: boolean;
    verifiedAt: string | null;
    /** null — менять можно сейчас */
    canChangeAt: string | null;
    /** true — для смены нужен пароль, false — код на email */
    passwordRequired: boolean;
}

export interface PhoneCodeSent {
    verificationId: string;
    phoneMasked: string;
    expiresAt: string;
    /** true — код отправлен и на email (аккаунт без пароля) */
    emailCodeRequired: boolean;
}

export interface PhoneConfirmRequest {
    verificationId: string;
    code: string;
}

export interface PhoneChangeRequest {
    newPhone: string;
    password?: string;
}

export interface PhoneChangeConfirmRequest extends PhoneConfirmRequest {
    emailCode?: string;
}
