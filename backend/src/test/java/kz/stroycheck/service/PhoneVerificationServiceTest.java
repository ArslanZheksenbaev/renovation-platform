package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.PhoneProperties;
import kz.stroycheck.config.SmsConfig;
import kz.stroycheck.dto.PhoneChangeRequest;
import kz.stroycheck.dto.PhoneCodeSent;
import kz.stroycheck.dto.PhoneConfirmRequest;
import kz.stroycheck.dto.PhoneStatus;
import kz.stroycheck.entity.PhoneVerification;
import kz.stroycheck.entity.PhoneVerificationPurpose;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.repository.PhoneVerificationRepository;
import kz.stroycheck.repository.SmsVerificationRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.AuthRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PhoneVerificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-26T10:00:00Z");
    private static final String OLD_PHONE = "+77001234567";
    private static final String NEW_PHONE = "+77009876543";

    @Mock
    private UserRepository userRepository;

    @Mock
    private PhoneVerificationRepository verificationRepository;

    @Mock
    private SmsVerificationRepository smsVerificationRepository;

    @Mock
    private SmsService smsService;

    @Mock
    private EmailService emailService;

    @Mock
    private SmsConfig smsConfig;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private TransactionTemplate transactionTemplate;

    private PhoneProperties properties;
    private PhoneVerificationService service;
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final OffsetDateTime now = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);
    private final UUID userId = UUID.randomUUID();
    private User user;

    @BeforeEach
    void setUp() {
        lenient().when(transactionTemplate.execute(any())).thenAnswer(inv -> {
            TransactionSynchronizationManager.initSynchronization();
            try {
                Object result = ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null);
                TransactionSynchronizationManager.getSynchronizations()
                        .forEach(TransactionSynchronization::afterCommit);
                return result;
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        });
        properties = new PhoneProperties();
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(1L);
        when(smsConfig.getCodeLength()).thenReturn(6);
        when(smsConfig.getCodeTtlSeconds()).thenReturn(300);
        when(smsConfig.getMaxAttempts()).thenReturn(3);
        when(smsConfig.getRateLimitPer10min()).thenReturn(3);
        when(passwordEncoder.encode(anyString())).thenAnswer(inv -> "h:" + inv.getArgument(0));
        when(passwordEncoder.matches(anyString(), anyString()))
                .thenAnswer(inv -> ("h:" + inv.getArgument(0)).equals(inv.getArgument(1)));
        when(verificationRepository.save(any(PhoneVerification.class))).thenAnswer(inv -> {
            PhoneVerification v = inv.getArgument(0);
            if (v.getId() == null) {
                v.setId(UUID.randomUUID());
            }
            return v;
        });
        when(verificationRepository.findFirstByUserIdAndPurposeAndVerifiedAtIsNotNullOrderByVerifiedAtDesc(
                        any(), any()))
                .thenReturn(Optional.empty());

        service = new PhoneVerificationService(
                userRepository,
                verificationRepository,
                smsVerificationRepository,
                smsService,
                emailService,
                smsConfig,
                properties,
                passwordEncoder,
                new SmsRateLimiter(redisTemplate, smsConfig, properties),
                new AuthRateLimiter(redisTemplate),
                clock,
                transactionTemplate);

        user = User.builder()
                .email("ivan@mail.kz")
                .phone(OLD_PHONE)
                .passwordHash("pw-hash")
                .role(UserRole.CUSTOMER)
                .fullName("Ivan")
                .build();
        user.setId(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private PhoneVerification stored(PhoneVerificationPurpose purpose, String phone, String oldPhone, String smsCode) {
        PhoneVerification v = PhoneVerification.builder()
                .user(user)
                .purpose(purpose)
                .phone(phone)
                .oldPhone(oldPhone)
                .codeHash("h:" + smsCode)
                .maxAttempts(3)
                .expiresAt(now.plusMinutes(5))
                .build();
        v.setId(UUID.randomUUID());
        when(verificationRepository.findForUpdateByIdAndUserId(v.getId(), userId))
                .thenReturn(Optional.of(v));
        return v;
    }

    private PhoneConfirmRequest confirm(PhoneVerification v, String code, String emailCode) {
        return new PhoneConfirmRequest(v.getId(), code, emailCode);
    }

    private BusinessException error(Runnable r) {
        return assertThrows(BusinessException.class, r::run);
    }

    // ── Status ──────────────────────────────────────────────────

    @Test
    void status_unverified_canChangeNow() {
        PhoneStatus status = service.getStatus(userId);

        assertEquals(OLD_PHONE, status.phone());
        assertFalse(status.verified());
        assertNull(status.canChangeAt());
        assertTrue(status.passwordRequired());
    }

    @Test
    void status_verifiedWithRecentChange_returnsCanChangeAt() {
        user.setPhoneVerifiedAt(now.minusDays(1));
        lastChangeAt(now.minusDays(10));

        PhoneStatus status = service.getStatus(userId);

        assertTrue(status.verified());
        assertEquals(now.minusDays(10).plusDays(30), status.canChangeAt());
    }

    @Test
    void status_noPassword_passwordNotRequired() {
        user.setPasswordHash(null);
        assertFalse(service.getStatus(userId).passwordRequired());
    }

    private void lastChangeAt(OffsetDateTime at) {
        PhoneVerification last = PhoneVerification.builder()
                .purpose(PhoneVerificationPurpose.CHANGE)
                .verifiedAt(at)
                .build();
        when(verificationRepository.findFirstByUserIdAndPurposeAndVerifiedAtIsNotNullOrderByVerifiedAtDesc(
                        userId, PhoneVerificationPurpose.CHANGE))
                .thenReturn(Optional.of(last));
    }

    // ── Verify: start ───────────────────────────────────────────

    @Test
    void startVerify_sendsSmsToCurrentPhone_storesHash_andCancelsPrevious() {
        PhoneCodeSent sent = service.startVerify(userId, "10.0.0.1", "UA");

        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(smsService).sendVerificationCode(eq(OLD_PHONE), code.capture());
        assertEquals(6, code.getValue().length());
        verify(verificationRepository).expireActiveByUserId(userId, now);
        ArgumentCaptor<PhoneVerification> saved = ArgumentCaptor.forClass(PhoneVerification.class);
        verify(verificationRepository).save(saved.capture());
        assertEquals("h:" + code.getValue(), saved.getValue().getCodeHash());
        assertEquals(PhoneVerificationPurpose.VERIFY, saved.getValue().getPurpose());
        assertEquals(now.plusSeconds(300), saved.getValue().getExpiresAt());
        assertEquals("10.0.0.1", saved.getValue().getIpAddress());
        assertEquals("+7 *** *** 45 67", sent.phoneMasked());
        assertFalse(sent.emailCodeRequired());
        assertNotNull(sent.verificationId());
    }

    @Test
    void startVerify_alreadyVerified() {
        user.setPhoneVerifiedAt(now.minusDays(1));

        assertEquals(
                ErrorCode.PHONE_ALREADY_VERIFIED,
                error(() -> service.startVerify(userId, null, null)).getErrorCode());
        verifyNoInteractions(smsService);
    }

    @Test
    void startVerify_smsFails_phoneCounterNotIncremented() {
        doThrow(new BusinessException(ErrorCode.SMS_SEND_FAILED))
                .when(smsService)
                .sendVerificationCode(anyString(), anyString());

        assertEquals(
                ErrorCode.SMS_SEND_FAILED,
                error(() -> service.startVerify(userId, null, null)).getErrorCode());
        verify(valueOperations, never()).increment("rate_limit:sms_phone:" + OLD_PHONE);
    }

    @Test
    void startVerify_phoneLimitExhausted_noSms() {
        when(valueOperations.get("rate_limit:sms_phone:" + OLD_PHONE)).thenReturn("5");

        assertEquals(
                ErrorCode.SMS_RATE_LIMITED,
                error(() -> service.startVerify(userId, null, null)).getErrorCode());
        verifyNoInteractions(smsService);
    }

    @Test
    void startVerify_phoneBelowLimit_countsSentSms() {
        when(valueOperations.get("rate_limit:sms_phone:" + OLD_PHONE)).thenReturn("4");

        service.startVerify(userId, null, null);

        verify(valueOperations).increment("rate_limit:sms_phone:" + OLD_PHONE);
        verify(redisTemplate).expire("rate_limit:sms_phone:" + OLD_PHONE, Duration.ofHours(24));
    }

    @Test
    void startVerify_userLimitExhausted() {
        when(valueOperations.increment("rate_limit:sms:" + userId)).thenReturn(4L);

        assertEquals(
                ErrorCode.SMS_RATE_LIMITED,
                error(() -> service.startVerify(userId, null, null)).getErrorCode());
        verifyNoInteractions(smsService);
    }

    // ── Verify: confirm ─────────────────────────────────────────

    @Test
    void confirmVerify_rightCode_confirmsPhone() {
        PhoneVerification v = stored(PhoneVerificationPurpose.VERIFY, OLD_PHONE, null, "123456");

        PhoneStatus status = service.confirmVerify(userId, confirm(v, "123456", null));

        assertTrue(status.verified());
        assertEquals(now, user.getPhoneVerifiedAt());
        assertEquals(now, v.getVerifiedAt());
        verify(userRepository).save(user);
    }

    @Test
    void confirmVerify_wrongCode_countsAttempt_andIsStillSaved() {
        PhoneVerification v = stored(PhoneVerificationPurpose.VERIFY, OLD_PHONE, null, "123456");

        BusinessException ex = error(() -> service.confirmVerify(userId, confirm(v, "000000", null)));

        assertEquals(ErrorCode.SMS_CODE_INVALID, ex.getErrorCode());
        assertEquals(1, v.getAttempts());
        assertNull(user.getPhoneVerifiedAt());
        verify(verificationRepository).save(v);
    }

    @Test
    void confirmVerify_expired() {
        PhoneVerification v = stored(PhoneVerificationPurpose.VERIFY, OLD_PHONE, null, "123456");
        v.setExpiresAt(now.minusSeconds(1));

        assertEquals(
                ErrorCode.SMS_CODE_EXPIRED,
                error(() -> service.confirmVerify(userId, confirm(v, "123456", null)))
                        .getErrorCode());
    }

    @Test
    void confirmVerify_attemptsExhausted_evenWithRightCode() {
        PhoneVerification v = stored(PhoneVerificationPurpose.VERIFY, OLD_PHONE, null, "123456");
        v.setAttempts(3);

        assertEquals(
                ErrorCode.SMS_TOO_MANY_ATTEMPTS,
                error(() -> service.confirmVerify(userId, confirm(v, "123456", null)))
                        .getErrorCode());
        assertNull(user.getPhoneVerifiedAt());
    }

    @Test
    void confirmVerify_foreignOrUnknownId_notFound() {
        PhoneConfirmRequest request = new PhoneConfirmRequest(UUID.randomUUID(), "123456", null);

        assertEquals(
                ErrorCode.PHONE_VERIFICATION_NOT_FOUND,
                error(() -> service.confirmVerify(userId, request)).getErrorCode());
    }

    @Test
    void confirmVerify_changeRecordUsedAsVerify_notFound() {
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");

        assertEquals(
                ErrorCode.PHONE_VERIFICATION_NOT_FOUND,
                error(() -> service.confirmVerify(userId, confirm(v, "123456", null)))
                        .getErrorCode());
    }

    @Test
    void confirmVerify_alreadyUsedCode_notFound() {
        PhoneVerification v = stored(PhoneVerificationPurpose.VERIFY, OLD_PHONE, null, "123456");
        v.setVerifiedAt(now.minusMinutes(1));

        assertEquals(
                ErrorCode.PHONE_VERIFICATION_NOT_FOUND,
                error(() -> service.confirmVerify(userId, confirm(v, "123456", null)))
                        .getErrorCode());
    }

    // ── Change: start ───────────────────────────────────────────

    @Test
    void startChange_withPassword_sendsSmsToNewPhone() {
        when(passwordEncoder.matches("secret", "pw-hash")).thenReturn(true);

        PhoneCodeSent sent = service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "secret"), "ip", "ua");

        verify(smsService).sendVerificationCode(eq(NEW_PHONE), anyString());
        ArgumentCaptor<PhoneVerification> saved = ArgumentCaptor.forClass(PhoneVerification.class);
        verify(verificationRepository).save(saved.capture());
        assertEquals(PhoneVerificationPurpose.CHANGE, saved.getValue().getPurpose());
        assertEquals(NEW_PHONE, saved.getValue().getPhone());
        assertEquals(OLD_PHONE, saved.getValue().getOldPhone());
        assertNull(saved.getValue().getEmailCodeHash());
        assertEquals("+7 *** *** 65 43", sent.phoneMasked());
        assertFalse(sent.emailCodeRequired());
        verifyNoInteractions(emailService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"87001234567", "+7700123456", "+7700123456a", "+1700123456789", ""})
    void startChange_badFormat(String phone) {
        BusinessException ex =
                error(() -> service.startChange(userId, new PhoneChangeRequest(phone, "secret"), null, null));
        assertEquals(ErrorCode.USER_INVALID_PHONE, ex.getErrorCode());
    }

    @Test
    void startChange_samePhone() {
        assertEquals(
                ErrorCode.PHONE_SAME,
                error(() -> service.startChange(userId, new PhoneChangeRequest(OLD_PHONE, "secret"), null, null))
                        .getErrorCode());
    }

    @Test
    void startChange_phoneTaken_rightPassword() {
        when(userRepository.existsByPhone(NEW_PHONE)).thenReturn(true);
        when(passwordEncoder.matches("secret", "pw-hash")).thenReturn(true);

        assertEquals(
                ErrorCode.AUTH_PHONE_ALREADY_EXISTS,
                error(() -> service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "secret"), null, null))
                        .getErrorCode());
        verifyNoInteractions(smsService);
    }

    @Test
    void startChange_phoneTaken_wrongPassword_doesNotRevealOccupancy() {
        when(userRepository.existsByPhone(NEW_PHONE)).thenReturn(true);

        assertEquals(
                ErrorCode.PHONE_REAUTH_FAILED,
                error(() -> service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "wrong"), null, null))
                        .getErrorCode());
        verify(userRepository, never()).existsByPhone(anyString());
    }

    @Test
    void startChange_phoneTaken_smsLimitExhausted_doesNotRevealOccupancy() {
        when(userRepository.existsByPhone(NEW_PHONE)).thenReturn(true);
        when(valueOperations.get("rate_limit:sms_phone:" + NEW_PHONE)).thenReturn("5");
        when(passwordEncoder.matches("secret", "pw-hash")).thenReturn(true);

        assertEquals(
                ErrorCode.SMS_RATE_LIMITED,
                error(() -> service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "secret"), null, null))
                        .getErrorCode());
        verify(userRepository, never()).existsByPhone(anyString());
    }

    @Test
    void startChange_noPassword_phoneTaken_codeSent_occupancyNotChecked() {
        user.setPasswordHash(null);
        when(userRepository.existsByPhone(NEW_PHONE)).thenReturn(true);

        PhoneCodeSent sent = service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, null), null, null);

        assertTrue(sent.emailCodeRequired());
        verify(userRepository, never()).existsByPhone(anyString());
        verify(smsService).sendVerificationCode(eq(NEW_PHONE), anyString());
    }

    @Test
    void startChange_phoneLimitChecked_beforeUserLimit() {
        when(valueOperations.get("rate_limit:sms_phone:" + NEW_PHONE)).thenReturn("5");
        when(passwordEncoder.matches("secret", "pw-hash")).thenReturn(true);

        error(() -> service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "secret"), null, null));

        verify(valueOperations, never()).increment("rate_limit:sms:" + userId);
    }

    @Test
    void startChange_cooldown_whenCurrentPhoneVerified() {
        user.setPhoneVerifiedAt(now.minusDays(10));
        lastChangeAt(now.minusDays(10));

        BusinessException ex =
                error(() -> service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "secret"), null, null));

        assertEquals(ErrorCode.PHONE_CHANGE_COOLDOWN, ex.getErrorCode());
        assertTrue(ex.getMessage().startsWith("2026-12-16T10:00:00"), ex.getMessage());
        verifyNoInteractions(smsService);
    }

    @Test
    void startChange_cooldownPassed_allowed() {
        user.setPhoneVerifiedAt(now.minusDays(40));
        lastChangeAt(now.minusDays(31));
        when(passwordEncoder.matches("secret", "pw-hash")).thenReturn(true);

        service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "secret"), null, null);

        verify(smsService).sendVerificationCode(eq(NEW_PHONE), anyString());
    }

    @Test
    void startChange_noCooldown_whenCurrentPhoneUnverified() {
        lastChangeAt(now.minusDays(1)); // an earlier change, but the current phone is not confirmed
        when(passwordEncoder.matches("secret", "pw-hash")).thenReturn(true);

        service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "secret"), null, null);

        verify(smsService).sendVerificationCode(eq(NEW_PHONE), anyString());
    }

    @Test
    void startChange_wrongPassword_countsFailure_noSms() {
        BusinessException ex =
                error(() -> service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "wrong"), null, null));

        assertEquals(ErrorCode.PHONE_REAUTH_FAILED, ex.getErrorCode());
        verify(valueOperations).increment("rate_limit:phone_reauth:" + userId);
        verify(redisTemplate).expire("rate_limit:phone_reauth:" + userId, Duration.ofMinutes(15));
        verifyNoInteractions(smsService);
    }

    @Test
    void startChange_missingPassword_isReauthFailure() {
        assertEquals(
                ErrorCode.PHONE_REAUTH_FAILED,
                error(() -> service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, null), null, null))
                        .getErrorCode());
        verifyNoInteractions(smsService);
    }

    @Test
    void startChange_tooManyPasswordFailures_rateLimited_evenWithRightPassword() {
        when(valueOperations.get("rate_limit:phone_reauth:" + userId)).thenReturn("5");
        when(passwordEncoder.matches("secret", "pw-hash")).thenReturn(true);

        assertEquals(
                ErrorCode.GENERAL_RATE_LIMIT,
                error(() -> service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "secret"), null, null))
                        .getErrorCode());
        verifyNoInteractions(smsService);
    }

    @Test
    void startChange_smsLimitOfNewNumber() {
        when(valueOperations.get("rate_limit:sms_phone:" + NEW_PHONE)).thenReturn("5");
        when(passwordEncoder.matches("secret", "pw-hash")).thenReturn(true);

        assertEquals(
                ErrorCode.SMS_RATE_LIMITED,
                error(() -> service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "secret"), null, null))
                        .getErrorCode());
        verifyNoInteractions(smsService);
    }

    @Test
    void startChange_noPassword_sendsEmailCodeAfterCommit_passwordIgnored() {
        user.setPasswordHash(null);

        PhoneCodeSent sent = service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, "ignored"), null, null);

        assertTrue(sent.emailCodeRequired());
        ArgumentCaptor<PhoneVerification> saved = ArgumentCaptor.forClass(PhoneVerification.class);
        verify(verificationRepository).save(saved.capture());
        assertNotNull(saved.getValue().getEmailCodeHash());
        assertEquals(now.plus(properties.getEmailCodeTtl()), saved.getValue().getExpiresAt());
        verify(emailService).sendEmail(eq("ivan@mail.kz"), anyString(), contains6DigitCode(saved.getValue()));
        verify(smsService).sendVerificationCode(eq(NEW_PHONE), anyString());
        verify(passwordEncoder, never()).matches(eq("ignored"), any());
    }

    private static String contains6DigitCode(PhoneVerification v) {
        return org.mockito.ArgumentMatchers.argThat(
                (String body) -> v.getEmailCodeHash().equals("h:" + body.replaceAll("^.*: (\\d{6})\\..*$", "$1")));
    }

    @Test
    void startChange_smsFails_emailCodeNotSent() {
        user.setPasswordHash(null);
        doThrow(new BusinessException(ErrorCode.SMS_SEND_FAILED))
                .when(smsService)
                .sendVerificationCode(anyString(), anyString());

        error(() -> service.startChange(userId, new PhoneChangeRequest(NEW_PHONE, null), null, null));

        verifyNoInteractions(emailService);
    }

    // ── Change: confirm ─────────────────────────────────────────

    @Test
    void confirmChange_success_changesPhone_expiresSignatureCodes_sendsMail() {
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");

        PhoneStatus status = service.confirmChange(userId, confirm(v, "123456", null));

        assertEquals(NEW_PHONE, user.getPhone());
        assertEquals(now, user.getPhoneVerifiedAt());
        assertEquals(now, v.getVerifiedAt());
        assertEquals(NEW_PHONE, status.phone());
        assertTrue(status.verified());
        assertEquals(now.plusDays(30), status.canChangeAt());
        verify(userRepository).saveAndFlush(user);
        verify(smsVerificationRepository).expireUnusedByUserId(userId, now);
        verify(emailService)
                .sendEmail(eq("ivan@mail.kz"), anyString(), org.mockito.ArgumentMatchers.contains("+7 *** *** 65 43"));
    }

    @Test
    void confirmChange_wrongSmsCode_countsAttempt_noChange() {
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");

        BusinessException ex = error(() -> service.confirmChange(userId, confirm(v, "000000", null)));

        assertEquals(ErrorCode.SMS_CODE_INVALID, ex.getErrorCode());
        assertEquals(1, v.getAttempts());
        assertEquals(OLD_PHONE, user.getPhone());
        verify(smsVerificationRepository, never()).expireUnusedByUserId(any(), any());
        verifyNoInteractions(emailService);
    }

    @Test
    void confirmChange_noPassword_missingEmailCode_reauthFailed() {
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");
        v.setEmailCodeHash("h:654321");

        assertEquals(
                ErrorCode.PHONE_REAUTH_FAILED,
                error(() -> service.confirmChange(userId, confirm(v, "123456", null)))
                        .getErrorCode());
        assertEquals(0, v.getAttempts());
        assertEquals(OLD_PHONE, user.getPhone());
    }

    @Test
    void confirmChange_noPassword_wrongEmailCode_countsAttempt() {
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");
        v.setEmailCodeHash("h:654321");

        BusinessException ex = error(() -> service.confirmChange(userId, confirm(v, "123456", "111111")));

        assertEquals(ErrorCode.SMS_CODE_INVALID, ex.getErrorCode());
        assertEquals(1, v.getAttempts());
        assertEquals(OLD_PHONE, user.getPhone());
    }

    @Test
    void confirmChange_noPassword_bothCodesRight() {
        user.setPasswordHash(null);
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");
        v.setEmailCodeHash("h:654321");

        PhoneStatus status = service.confirmChange(userId, confirm(v, "123456", "654321"));

        assertEquals(NEW_PHONE, status.phone());
        assertFalse(status.passwordRequired());
    }

    @Test
    void confirmChange_phoneTakenMeanwhile() {
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");
        when(userRepository.existsByPhone(NEW_PHONE)).thenReturn(true);

        assertEquals(
                ErrorCode.AUTH_PHONE_ALREADY_EXISTS,
                error(() -> service.confirmChange(userId, confirm(v, "123456", null)))
                        .getErrorCode());
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void confirmChange_noPassword_phoneTaken_afterBothCodes() {
        user.setPasswordHash(null);
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");
        v.setEmailCodeHash("h:654321");
        when(userRepository.existsByPhone(NEW_PHONE)).thenReturn(true);

        assertEquals(
                ErrorCode.AUTH_PHONE_ALREADY_EXISTS,
                error(() -> service.confirmChange(userId, confirm(v, "123456", "654321")))
                        .getErrorCode());
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void confirmChange_raceOnUniqueIndex_isPhoneAlreadyExists() {
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");
        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException(
                        "could not execute statement",
                        new RuntimeException(
                                "ERROR: duplicate key value violates unique constraint \"users_phone_key\"")));

        assertEquals(
                ErrorCode.AUTH_PHONE_ALREADY_EXISTS,
                error(() -> service.confirmChange(userId, confirm(v, "123456", null)))
                        .getErrorCode());
        verifyNoInteractions(emailService);
    }

    @Test
    void confirmChange_otherIntegrityViolation_rethrown() {
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");
        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException(
                        "x", new RuntimeException("violates not-null constraint \"users_full_name_key2\"")));

        assertThrows(
                DataIntegrityViolationException.class, () -> service.confirmChange(userId, confirm(v, "123456", null)));
    }

    @Test
    void confirmChange_phoneChangedSinceStart_notFound() {
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, "+77005555555", "123456");

        assertEquals(
                ErrorCode.PHONE_VERIFICATION_NOT_FOUND,
                error(() -> service.confirmChange(userId, confirm(v, "123456", null)))
                        .getErrorCode());
    }

    @Test
    void confirmChange_expired() {
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");
        v.setExpiresAt(now.minusSeconds(1));

        assertEquals(
                ErrorCode.SMS_CODE_EXPIRED,
                error(() -> service.confirmChange(userId, confirm(v, "123456", null)))
                        .getErrorCode());
    }

    @Test
    void confirmChange_attemptsExhausted() {
        PhoneVerification v = stored(PhoneVerificationPurpose.CHANGE, NEW_PHONE, OLD_PHONE, "123456");
        v.setAttempts(3);

        assertEquals(
                ErrorCode.SMS_TOO_MANY_ATTEMPTS,
                error(() -> service.confirmChange(userId, confirm(v, "123456", null)))
                        .getErrorCode());
    }

    @Test
    void confirmChange_foreignId_notFound() {
        assertEquals(
                ErrorCode.PHONE_VERIFICATION_NOT_FOUND,
                error(() -> service.confirmChange(userId, new PhoneConfirmRequest(UUID.randomUUID(), "1", null)))
                        .getErrorCode());
    }
}
