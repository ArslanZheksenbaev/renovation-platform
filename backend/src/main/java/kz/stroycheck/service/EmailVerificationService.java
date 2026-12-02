package kz.stroycheck.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.config.EmailVerificationConfig;
import kz.stroycheck.entity.EmailVerification;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.EmailVerificationRepository;
import kz.stroycheck.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for handling email verification flow.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailVerificationService {

    private final EmailVerificationRepository verificationRepository;
    private final UserRepository userRepository;
    private final EmailService emailService;
    private final EmailVerificationConfig config;
    private final StringRedisTemplate redisTemplate;

    /**
     * Generate a verification token and send an email to the user.
     *
     * @param user the user to verify
     */
    // REQUIRES_NEW: called after the registration commit, the token must be saved in its own transaction
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void sendVerificationEmail(User user) {
        if (!config.isEnabled()) {
            log.info("Email verification is disabled. Skipping for user: {}", user.getEmail());
            return;
        }

        if (user.getIsEmailVerified()) {
            throw new BusinessException(ErrorCode.EMAIL_ALREADY_VERIFIED, "Email is already verified");
        }

        checkRateLimit(user.getId());

        String token;
        do {
            token = String.valueOf(
                    java.util.concurrent.ThreadLocalRandom.current().nextInt(100000, 1000000));
        } while (verificationRepository.findByToken(token).isPresent());
        OffsetDateTime expiresAt = OffsetDateTime.now().plusHours(config.getTokenTtlHours());

        EmailVerification verification = EmailVerification.builder()
                .user(user)
                .token(token)
                .expiresAt(expiresAt)
                .build();

        verificationRepository.save(verification);

        String emailBody = buildEmailBody(user.getFullName(), token);

        emailService.sendEmail(user.getEmail(), "Verify your email - StroyCheck KZ", emailBody);
        log.info("Verification email sent to {}", user.getEmail());
    }

    /**
     * Resend verification email for a user.
     *
     * @param userId the user ID
     */
    @Transactional
    public void resendVerificationEmail(UUID userId) {
        User user = userRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));

        sendVerificationEmail(user);
    }

    /**
     * Verify an email address using the provided token.
     *
     * @param token the verification token
     */
    @Transactional
    public void verifyEmail(String token) {
        EmailVerification verification = verificationRepository
                .findByToken(token)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.EMAIL_VERIFICATION_INVALID_TOKEN, "Invalid verification token"));

        if (verification.isUsed()) {
            throw new BusinessException(ErrorCode.EMAIL_VERIFICATION_INVALID_TOKEN, "Token has already been used");
        }

        if (verification.isExpired()) {
            throw new BusinessException(ErrorCode.EMAIL_VERIFICATION_EXPIRED_TOKEN, "Verification token has expired");
        }

        verification.setVerifiedAt(OffsetDateTime.now());
        verificationRepository.save(verification);

        User user = verification.getUser();
        user.setIsEmailVerified(true);
        userRepository.save(user);

        log.info("Email verified successfully for user: {}", user.getEmail());
    }

    private void checkRateLimit(UUID userId) {
        String key = "rate_limit:email:" + userId;
        Long recentCount = redisTemplate.opsForValue().increment(key);
        if (recentCount != null && recentCount == 1L) {
            redisTemplate.expire(key, Duration.ofHours(1));
        }

        if (recentCount != null && recentCount > config.getResendLimitPerHour()) {
            throw new BusinessException(
                    ErrorCode.EMAIL_VERIFICATION_RATE_LIMITED,
                    "Too many verification requests. Please try again later.");
        }
    }

    private String buildEmailBody(String fullName, String code) {
        return String.format(
                """
                <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; background-color: #f9f9f9; padding: 20px; border-radius: 8px;">
                    <h2 style="color: #333;">Добро пожаловать в StroyCheck KZ!</h2>
                    <p style="color: #555; font-size: 16px;">Здравствуйте, %s,</p>
                    <p style="color: #555; font-size: 16px;">Спасибо за регистрацию. Ваш код подтверждения Email:</p>
                    <div style="margin: 30px 0; text-align: center;">
                        <span style="background-color: #007bff; color: white; padding: 15px 30px; font-size: 24px; font-weight: bold; letter-spacing: 5px; border-radius: 8px; display: inline-block;">
                            %s
                        </span>
                    </div>
                    <p style="color: #777; font-size: 14px;">Код действителен в течение %d часов.</p>
                    <p style="color: #777; font-size: 14px;">Если вы не регистрировались на нашем сайте, просто проигнорируйте это письмо.</p>
                </div>
                """,
                fullName, code, config.getTokenTtlHours());
    }

    /**
     * Cleanup expired tokens daily.
     */
    @Scheduled(cron = "0 0 0 * * ?") // Every day at midnight
    @Transactional
    public void cleanupExpiredTokens() {
        log.info("Starting cleanup of expired email verification tokens");
        verificationRepository.deleteByExpiresAtBeforeAndVerifiedAtIsNull(OffsetDateTime.now());
        log.info("Finished cleanup of expired email verification tokens");
    }
}
