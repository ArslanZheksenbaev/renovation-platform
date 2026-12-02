package kz.stroycheck.service;

/**
 * Interface for sending SMS messages.
 * <p>
 * Implementations:
 * <ul>
 *   <li>{@link SmsServiceStub} — logs to console (dev/test)</li>
 *   <li>{@link SmscKzSmsService} — sends via SMSC.kz API (production)</li>
 * </ul>
 * </p>
 */
public interface SmsService {

    /**
     * Send a verification SMS code to the specified phone number.
     *
     * @param phone   recipient phone number in format +7XXXXXXXXXX
     * @param code    verification code (6 digits)
     * @throws kz.stroycheck.exception.BusinessException if sending fails
     */
    void sendVerificationCode(String phone, String code);
}
