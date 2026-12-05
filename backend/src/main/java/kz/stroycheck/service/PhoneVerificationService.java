package kz.stroycheck.service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import kz.stroycheck.config.PhoneProperties;
import kz.stroycheck.config.SmsConfig;
import kz.stroycheck.dto.PhoneChangeRequest;
import kz.stroycheck.dto.PhoneCodeSent;
import kz.stroycheck.dto.PhoneConfirmRequest;
import kz.stroycheck.dto.PhoneStatus;
import kz.stroycheck.entity.PhoneVerification;
import kz.stroycheck.entity.PhoneVerificationPurpose;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.DataIntegrityConstraints;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.PhoneVerificationRepository;
import kz.stroycheck.repository.SmsVerificationRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.AuthRateLimiter;
import kz.stroycheck.util.AfterCommit;
import kz.stroycheck.util.SmsCodes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Confirmation and self-service change of the user's phone (TZ-6).
 * <ul>
 *   <li>Confirm: an SMS code to the current number proves the user owns it.</li>
 *   <li>Change: identity check (password, or a code to the account email when there is no password), then an SMS
 *       code to the new number. Afterwards the unused contract signature codes expire and the email is notified.</li>
 * </ul>
 * Writes run in a {@link TransactionTemplate}: a wrong code must keep the attempt counter (the failure is thrown
 * after the commit), and a race on {@code users_phone_key} surfaces after the rollback as a business error.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PhoneVerificationService {

    private static final Pattern PHONE_FORMAT = Pattern.compile("^\\+7\\d{10}$");
    private static final int EMAIL_CODE_LENGTH = 6;
    private static final String PHONE_TAKEN_MESSAGE =
            "Номер уже используется другим аккаунтом. Если это ваш номер — напишите в поддержку";

    private final UserRepository userRepository;
    private final PhoneVerificationRepository verificationRepository;
    private final SmsVerificationRepository smsVerificationRepository;
    private final SmsService smsService;
    private final EmailService emailService;
    private final SmsConfig smsConfig;
    private final PhoneProperties properties;
    private final PasswordEncoder passwordEncoder;
    private final SmsRateLimiter smsRateLimiter;
    private final AuthRateLimiter authRateLimiter;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    /** Outcome of a confirmation: a wrong code is returned (not thrown) so the attempt counter is committed. */
    private record Attempt<T>(T value, BusinessException failure) {
        static <T> Attempt<T> ok(T value) {
            return new Attempt<>(value, null);
        }

        static <T> Attempt<T> failed(BusinessException failure) {
            return new Attempt<>(null, failure);
        }

        T getOrThrow() {
            if (failure != null) {
                throw failure;
            }
            return value;
        }
    }

    // ── Status ──────────────────────────────────────────────────

    public PhoneStatus getStatus(UUID userId) {
        User user = loadUser(userId);
        return toStatus(user, canChangeAt(user, OffsetDateTime.now(clock)));
    }

    // ── Confirm the current phone ───────────────────────────────

    public PhoneCodeSent startVerify(UUID userId, String ipAddress, String userAgent) {
        return inTransaction(() -> {
            User user = loadUser(userId);
            if (user.getPhoneVerifiedAt() != null) {
                throw new BusinessException(ErrorCode.PHONE_ALREADY_VERIFIED);
            }
            return issue(
                    user,
                    PhoneVerificationPurpose.VERIFY,
                    user.getPhone(),
                    null,
                    false,
                    () -> {},
                    ipAddress,
                    userAgent);
        });
    }

    public PhoneStatus confirmVerify(UUID userId, PhoneConfirmRequest request) {
        return inTransaction(() -> doConfirmVerify(userId, request)).getOrThrow();
    }

    private Attempt<PhoneStatus> doConfirmVerify(UUID userId, PhoneConfirmRequest request) {
        User user = loadUser(userId);
        OffsetDateTime now = OffsetDateTime.now(clock);
        PhoneVerification verification =
                loadActive(userId, request.verificationId(), PhoneVerificationPurpose.VERIFY, now);
        if (!verification.getPhone().equals(user.getPhone())) {
            throw new BusinessException(ErrorCode.PHONE_VERIFICATION_NOT_FOUND);
        }
        if (user.getPhoneVerifiedAt() != null) {
            throw new BusinessException(ErrorCode.PHONE_ALREADY_VERIFIED);
        }
        BusinessException wrong = checkCodes(verification, request);
        if (wrong != null) {
            return Attempt.failed(wrong);
        }

        verification.setVerifiedAt(now);
        verificationRepository.save(verification);
        user.setPhoneVerifiedAt(now);
        userRepository.save(user);
        log.info("Phone confirmed: userId={}, phone={}", userId, ContractSigningService.maskPhone(user.getPhone()));
        return Attempt.ok(toStatus(user, canChangeAt(user, now)));
    }

    // ── Change the phone ────────────────────────────────────────

    public PhoneCodeSent startChange(UUID userId, PhoneChangeRequest request, String ipAddress, String userAgent) {
        return inTransaction(() -> {
            User user = loadUser(userId);
            OffsetDateTime now = OffsetDateTime.now(clock);

            String newPhone =
                    request.newPhone() == null ? "" : request.newPhone().trim();
            if (!PHONE_FORMAT.matcher(newPhone).matches()) {
                throw new BusinessException(ErrorCode.USER_INVALID_PHONE, "Phone must be in +7XXXXXXXXXX format");
            }
            if (newPhone.equals(user.getPhone())) {
                throw new BusinessException(ErrorCode.PHONE_SAME);
            }
            OffsetDateTime canChangeAt = canChangeAt(user, now);
            if (canChangeAt != null) {
                throw new BusinessException(
                        ErrorCode.PHONE_CHANGE_COOLDOWN, canChangeAt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            }

            boolean emailCodeRequired = user.getPasswordHash() == null;
            if (!emailCodeRequired) {
                checkPassword(user, request.password());
            }
            // Occupancy is revealed only after the identity check and the SMS limits, so it cannot be probed
            // for free. An account without a password learns it only on confirm, after both codes.
            Runnable checkPhoneFree = emailCodeRequired
                    ? () -> {}
                    : () -> {
                        if (userRepository.existsByPhone(newPhone)) {
                            throw new BusinessException(ErrorCode.AUTH_PHONE_ALREADY_EXISTS, PHONE_TAKEN_MESSAGE);
                        }
                    };
            return issue(
                    user,
                    PhoneVerificationPurpose.CHANGE,
                    newPhone,
                    user.getPhone(),
                    emailCodeRequired,
                    checkPhoneFree,
                    ipAddress,
                    userAgent);
        });
    }

    public PhoneStatus confirmChange(UUID userId, PhoneConfirmRequest request) {
        try {
            return inTransaction(() -> doConfirmChange(userId, request)).getOrThrow();
        } catch (DataIntegrityViolationException e) {
            if (DataIntegrityConstraints.violatedConstraint(e)
                    .filter("users_phone_key"::equals)
                    .isPresent()) {
                throw new BusinessException(ErrorCode.AUTH_PHONE_ALREADY_EXISTS, PHONE_TAKEN_MESSAGE);
            }
            throw e;
        }
    }

    private Attempt<PhoneStatus> doConfirmChange(UUID userId, PhoneConfirmRequest request) {
        User user = loadUser(userId);
        OffsetDateTime now = OffsetDateTime.now(clock);
        PhoneVerification verification =
                loadActive(userId, request.verificationId(), PhoneVerificationPurpose.CHANGE, now);
        if (!verification.getOldPhone().equals(user.getPhone())) {
            throw new BusinessException(ErrorCode.PHONE_VERIFICATION_NOT_FOUND);
        }
        if (verification.getEmailCodeHash() != null
                && (request.emailCode() == null || request.emailCode().isBlank())) {
            throw new BusinessException(ErrorCode.PHONE_REAUTH_FAILED, "Enter the code sent to your email");
        }
        BusinessException wrong = checkCodes(verification, request);
        if (wrong != null) {
            return Attempt.failed(wrong);
        }

        String newPhone = verification.getPhone();
        if (userRepository.existsByPhone(newPhone)) {
            throw new BusinessException(ErrorCode.AUTH_PHONE_ALREADY_EXISTS, PHONE_TAKEN_MESSAGE);
        }

        verification.setVerifiedAt(now);
        verificationRepository.save(verification);
        user.setPhone(newPhone);
        user.setPhoneVerifiedAt(now);
        userRepository.saveAndFlush(user); // a race on users_phone_key fails here

        // a signature code sent to the old number must not be accepted any more
        int expired = smsVerificationRepository.expireUnusedByUserId(userId, now);
        log.info(
                "Phone changed: userId={}, from={}, to={}, expiredSignatureCodes={}",
                userId,
                ContractSigningService.maskPhone(verification.getOldPhone()),
                ContractSigningService.maskPhone(newPhone),
                expired);
        sendPhoneChangedMail(user, newPhone);
        return Attempt.ok(toStatus(user, now.plus(properties.getChangeCooldown())));
    }

    // ── Internals ───────────────────────────────────────────────

    private PhoneCodeSent issue(
            User user,
            PhoneVerificationPurpose purpose,
            String phone,
            String oldPhone,
            boolean emailCodeRequired,
            Runnable afterLimits,
            String ipAddress,
            String userAgent) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        verificationRepository.expireActiveByUserId(user.getId(), now);
        // the per-phone limit first: a number at its daily limit must not spend the shared per-user limit
        smsRateLimiter.checkPhone(phone);
        smsRateLimiter.checkUser(user.getId());
        afterLimits.run();

        String smsCode = SmsCodes.generate(smsConfig.getCodeLength());
        String emailCode = emailCodeRequired ? SmsCodes.generate(EMAIL_CODE_LENGTH) : null;
        Duration ttl = Duration.ofSeconds(smsConfig.getCodeTtlSeconds());
        if (emailCodeRequired && properties.getEmailCodeTtl().compareTo(ttl) > 0) {
            ttl = properties.getEmailCodeTtl(); // one expires_at for both codes: the longer lifetime wins
        }
        PhoneVerification verification = verificationRepository.save(PhoneVerification.builder()
                .user(user)
                .purpose(purpose)
                .phone(phone)
                .oldPhone(oldPhone)
                .codeHash(passwordEncoder.encode(smsCode))
                .emailCodeHash(emailCode == null ? null : passwordEncoder.encode(emailCode))
                .maxAttempts(smsConfig.getMaxAttempts())
                .expiresAt(now.plus(ttl))
                .ipAddress(truncate(ipAddress, 45))
                .userAgent(truncate(userAgent, 500))
                .build());

        if (emailCode != null) {
            sendEmailCodeAfterCommit(user, emailCode);
        }
        smsService.sendVerificationCode(phone, smsCode); // a failure rolls the record back
        smsRateLimiter.recordPhoneSent(phone);

        log.info(
                "Phone code sent: userId={}, purpose={}, phone={}",
                user.getId(),
                purpose,
                ContractSigningService.maskPhone(phone));
        return new PhoneCodeSent(
                verification.getId(), SmsCodes.maskForDisplay(phone), verification.getExpiresAt(), emailCodeRequired);
    }

    private void checkPassword(User user, String password) {
        String key = "rate_limit:phone_reauth:" + user.getId();
        authRateLimiter.checkThreshold(
                key, properties.getReauthMaxFailures(), "Too many failed attempts. Please try again later.");
        if (password == null || password.isBlank() || !passwordEncoder.matches(password, user.getPasswordHash())) {
            authRateLimiter.increment(key, properties.getReauthWindow());
            throw new BusinessException(ErrorCode.PHONE_REAUTH_FAILED, "Wrong password");
        }
    }

    private PhoneVerification loadActive(UUID userId, UUID id, PhoneVerificationPurpose purpose, OffsetDateTime now) {
        PhoneVerification verification = verificationRepository
                .findForUpdateByIdAndUserId(id, userId)
                .filter(v -> v.getPurpose() == purpose && v.getVerifiedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.PHONE_VERIFICATION_NOT_FOUND));
        if (verification.isExpiredAt(now)) {
            throw new BusinessException(ErrorCode.SMS_CODE_EXPIRED);
        }
        if (verification.isMaxAttemptsExceeded()) {
            throw new BusinessException(ErrorCode.SMS_TOO_MANY_ATTEMPTS);
        }
        return verification;
    }

    /** Counts the attempt; returns the error for a wrong code, or null when the code(s) are right. */
    private BusinessException checkCodes(PhoneVerification verification, PhoneConfirmRequest request) {
        verification.setAttempts(verification.getAttempts() + 1);
        boolean smsOk = passwordEncoder.matches(request.code(), verification.getCodeHash());
        boolean emailOk = verification.getEmailCodeHash() == null
                || passwordEncoder.matches(request.emailCode(), verification.getEmailCodeHash());
        verificationRepository.save(verification);
        if (smsOk && emailOk) {
            return null;
        }
        int remaining = verification.getMaxAttempts() - verification.getAttempts();
        return new BusinessException(
                ErrorCode.SMS_CODE_INVALID, String.format("Invalid code. %d attempt(s) remaining.", remaining));
    }

    /** Null when the phone can be changed now: not confirmed yet, or the last change is older than the cooldown. */
    private OffsetDateTime canChangeAt(User user, OffsetDateTime now) {
        if (user.getPhoneVerifiedAt() == null) {
            return null;
        }
        return verificationRepository
                .findFirstByUserIdAndPurposeAndVerifiedAtIsNotNullOrderByVerifiedAtDesc(
                        user.getId(), PhoneVerificationPurpose.CHANGE)
                .map(last -> last.getVerifiedAt().plus(properties.getChangeCooldown()))
                .filter(at -> at.isAfter(now))
                .orElse(null);
    }

    private PhoneStatus toStatus(User user, OffsetDateTime canChangeAt) {
        return new PhoneStatus(
                user.getPhone(),
                user.getPhoneVerifiedAt() != null,
                user.getPhoneVerifiedAt(),
                canChangeAt,
                user.getPasswordHash() != null);
    }

    private void sendEmailCodeAfterCommit(User user, String code) {
        String to = user.getEmail();
        long minutes = Math.max(1, properties.getEmailCodeTtl().toMinutes());
        sendMailAfterCommit(
                user,
                to,
                "Код для смены номера телефона",
                "Код для смены номера телефона в StroyCheck KZ: " + code + ". Он действует " + minutes
                        + " мин. Если это не вы — никому не сообщайте код и напишите в поддержку.");
    }

    private void sendPhoneChangedMail(User user, String newPhone) {
        sendMailAfterCommit(
                user,
                user.getEmail(),
                "Номер телефона изменён",
                "Номер телефона в StroyCheck KZ изменён на " + SmsCodes.maskForDisplay(newPhone)
                        + ". Если это не вы — срочно напишите в поддержку.");
    }

    private void sendMailAfterCommit(User user, String to, String subject, String body) {
        UUID userId = user.getId();
        AfterCommit.run(() -> {
            try {
                emailService.sendEmail(to, subject, body);
            } catch (Exception e) {
                log.error("Failed to send phone email to user {}: {}", userId, e.getMessage());
            }
        });
    }

    private User loadUser(UUID userId) {
        return userRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));
    }

    private <T> T inTransaction(Supplier<T> work) {
        return transactionTemplate.execute(status -> work.get());
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
