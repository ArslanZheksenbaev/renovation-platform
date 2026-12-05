package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.EmailVerificationConfig;
import kz.stroycheck.entity.EmailVerification;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.repository.EmailVerificationRepository;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class EmailVerificationServiceTest {

    @Mock
    private EmailVerificationRepository verificationRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private EmailService emailService;

    @Mock
    private EmailVerificationConfig config;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @InjectMocks
    private EmailVerificationService emailVerificationService;

    private User testUser;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        testUser =
                User.builder().email("test@example.com").isEmailVerified(false).build();
        testUser.setId(userId);
    }

    @Test
    void sendVerificationEmail_Success() {
        when(config.isEnabled()).thenReturn(true);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(1L);
        when(config.getResendLimitPerHour()).thenReturn(3);
        when(verificationRepository.findByToken(anyString())).thenReturn(Optional.empty());
        when(config.getTokenTtlHours()).thenReturn(24);

        emailVerificationService.sendVerificationEmail(testUser);

        verify(verificationRepository).save(any(EmailVerification.class));
        verify(emailService).sendEmail(eq("test@example.com"), anyString(), anyString());
    }

    @Test
    void sendVerificationEmail_DisabledConfig() {
        when(config.isEnabled()).thenReturn(false);

        emailVerificationService.sendVerificationEmail(testUser);

        verify(verificationRepository, never()).save(any());
        verify(emailService, never()).sendEmail(any(), any(), any());
    }

    @Test
    void sendVerificationEmail_FailsIfAlreadyVerified() {
        when(config.isEnabled()).thenReturn(true);
        testUser.setIsEmailVerified(true);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> emailVerificationService.sendVerificationEmail(testUser));
        assertEquals(ErrorCode.EMAIL_ALREADY_VERIFIED, ex.getErrorCode());
    }

    @Test
    void sendVerificationEmail_RateLimited() {
        when(config.isEnabled()).thenReturn(true);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(4L);
        when(config.getResendLimitPerHour()).thenReturn(3);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> emailVerificationService.sendVerificationEmail(testUser));
        assertEquals(ErrorCode.EMAIL_VERIFICATION_RATE_LIMITED, ex.getErrorCode());
    }

    @Test
    void verifyEmail_Success() {
        EmailVerification ev = EmailVerification.builder()
                .user(testUser)
                .token("123456")
                .expiresAt(OffsetDateTime.now().plusHours(1))
                .build();
        when(verificationRepository.findByToken("123456")).thenReturn(Optional.of(ev));

        emailVerificationService.verifyEmail("123456");

        assertTrue(testUser.getIsEmailVerified());
        assertNotNull(ev.getVerifiedAt());
        verify(verificationRepository).save(ev);
        verify(userRepository).save(testUser);
    }

    @Test
    void verifyEmail_FailsIfUsed() {
        EmailVerification ev = EmailVerification.builder()
                .user(testUser)
                .token("123456")
                .expiresAt(OffsetDateTime.now().plusHours(1))
                .verifiedAt(OffsetDateTime.now())
                .build();
        when(verificationRepository.findByToken("123456")).thenReturn(Optional.of(ev));

        assertThrows(BusinessException.class, () -> emailVerificationService.verifyEmail("123456"));
    }

    @Test
    void verifyEmail_FailsIfExpired() {
        EmailVerification ev = EmailVerification.builder()
                .user(testUser)
                .token("123456")
                .expiresAt(OffsetDateTime.now().minusHours(1))
                .build();
        when(verificationRepository.findByToken("123456")).thenReturn(Optional.of(ev));

        assertThrows(BusinessException.class, () -> emailVerificationService.verifyEmail("123456"));
    }

    @Test
    void cleanupExpiredTokens() {
        emailVerificationService.cleanupExpiredTokens();
        verify(verificationRepository).deleteByExpiresAtBeforeAndVerifiedAtIsNull(any());
    }
}
