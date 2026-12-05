package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A code was sent; only the masked number is returned (TZ-6). */
public record PhoneCodeSent(
        UUID verificationId, String phoneMasked, OffsetDateTime expiresAt, boolean emailCodeRequired) {}
