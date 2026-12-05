package kz.stroycheck.entity;

/** Why a phone code was issued (TZ-6). */
public enum PhoneVerificationPurpose {
    /** Confirm the current phone. */
    VERIFY,
    /** Change the phone to a new number. */
    CHANGE
}
