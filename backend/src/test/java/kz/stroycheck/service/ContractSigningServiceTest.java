package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.SmsConfig;
import kz.stroycheck.dto.ContractDto;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.kafka.event.ContractPdfEvent;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.repository.SmsVerificationRepository;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractSigningServiceTest {

    @Mock
    private ContractRepository contractRepository;

    @Mock
    private SmsVerificationRepository smsVerificationRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SmsService smsService;

    @Mock
    private SmsConfig smsConfig;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private ContractHistoryService historyService;

    private ContractSigningService signingService;

    private Contract contract;
    private User customer;
    private User brigade;
    private final UUID contractId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        signingService = new ContractSigningService(
                contractRepository,
                smsVerificationRepository,
                userRepository,
                smsService,
                smsConfig,
                passwordEncoder,
                eventPublisher,
                new SmsRateLimiter(redisTemplate, smsConfig, new kz.stroycheck.config.PhoneProperties()),
                historyService,
                Clock.systemDefaultZone());

        customer = User.builder().phone("+77001111111").build();
        customer.setId(UUID.randomUUID());
        brigade = User.builder().phone("+77002222222").build();
        brigade.setId(UUID.randomUUID());
        Order order = Order.builder().customer(customer).brigade(brigade).build();
        order.setId(UUID.randomUUID());

        contract = Contract.builder()
                .order(order)
                .number("SC-2026-000001")
                .revision(2)
                .pdfRevision(2)
                .pdfKey("contracts/x/r2.pdf")
                .pdfSha256("abc123")
                .customerPhone("+77001111111")
                .brigadePhone("+77002222222")
                .status(ContractStatus.PENDING_SIGN)
                .build();
        contract.setId(contractId);

        when(contractRepository.findById(contractId)).thenReturn(Optional.of(contract));
        when(contractRepository.findByIdWithLock(contractId)).thenReturn(Optional.of(contract));
        when(contractRepository.save(any(Contract.class))).thenAnswer(i -> i.getArgument(0));
        when(userRepository.findById(customer.getId())).thenReturn(Optional.of(customer));
        when(userRepository.findById(brigade.getId())).thenReturn(Optional.of(brigade));
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(1L);
        when(smsConfig.getCodeLength()).thenReturn(6);
        when(smsConfig.getRateLimitPer10min()).thenReturn(3);
        when(smsConfig.getCodeTtlSeconds()).thenReturn(300);
        when(smsConfig.getMaxAttempts()).thenReturn(3);
        when(passwordEncoder.encode(anyString())).thenReturn("hashed_code");
    }

    private SmsVerification pending(User user, int revision) {
        SmsVerification v = SmsVerification.builder()
                .contract(contract)
                .user(user)
                .phone(user.getPhone())
                .codeHash("hashed_code")
                .expiresAt(OffsetDateTime.now().plusMinutes(5))
                .maxAttempts(3)
                .contractRevision(revision)
                .build();
        when(smsVerificationRepository.findFirstByContractIdAndUserIdAndVerifiedAtIsNullOrderByCreatedAtDesc(
                        contractId, user.getId()))
                .thenReturn(Optional.of(v));
        return v;
    }

    // ── Request ─────────────────────────────────────────────────

    @Test
    void request_sendsToAccountPhone_andBindsRevisionAndHash() {
        contract.setCustomerPhone("+77779999999"); // typed into the contract: must not be used (K-3)

        String result = signingService.requestSignature(contractId, customer.getId());

        assertTrue(result.contains("***1111"));
        verify(smsService).sendVerificationCode(eq("+77001111111"), anyString());
        ArgumentCaptor<SmsVerification> saved = ArgumentCaptor.forClass(SmsVerification.class);
        verify(smsVerificationRepository).save(saved.capture());
        assertEquals(2, saved.getValue().getContractRevision());
        assertEquals("abc123", saved.getValue().getDocumentSha256());
    }

    @Test
    void request_draft_noSmsAndNoRateLimit() {
        contract.setStatus(ContractStatus.PENDING_FILLING);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> signingService.requestSignature(contractId, customer.getId()));
        assertEquals(ErrorCode.CONTRACT_NOT_SIGNABLE, ex.getErrorCode());
        verify(smsService, never()).sendVerificationCode(anyString(), anyString());
        verify(valueOperations, never()).increment(anyString()); // K-1
    }

    @Test
    void request_pdfOfOldRevision_notSignable() {
        contract.setRevision(3);

        assertThrows(BusinessException.class, () -> signingService.requestSignature(contractId, customer.getId()));
        verify(smsService, never()).sendVerificationCode(anyString(), anyString());
    }

    @Test
    void request_strangerWithPartyPhone_forbidden() {
        // K-2: a user whose phone was typed into the contract is not a party
        User stranger = User.builder().phone("+77002222222").build();
        stranger.setId(UUID.randomUUID());
        when(userRepository.findById(stranger.getId())).thenReturn(Optional.of(stranger));

        assertThrows(ForbiddenException.class, () -> signingService.requestSignature(contractId, stranger.getId()));
        verify(smsService, never()).sendVerificationCode(anyString(), anyString());
    }

    @Test
    void request_rateLimited() {
        when(valueOperations.increment(anyString())).thenReturn(4L);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> signingService.requestSignature(contractId, customer.getId()));
        assertEquals(ErrorCode.SMS_RATE_LIMITED, ex.getErrorCode());
        verify(smsService, never()).sendVerificationCode(anyString(), anyString());
    }

    @Test
    void request_alreadySigned() {
        contract.setStatus(ContractStatus.CUSTOMER_SIGNED);
        contract.setCustomerSignedAt(OffsetDateTime.now());

        BusinessException ex = assertThrows(
                BusinessException.class, () -> signingService.requestSignature(contractId, customer.getId()));
        assertEquals(ErrorCode.CONTRACT_ALREADY_SIGNED, ex.getErrorCode());
    }

    // ── Verify ──────────────────────────────────────────────────

    @Test
    void verify_customerSigns_storesEvidence() {
        SmsVerification v = pending(customer, 2);
        when(passwordEncoder.matches("123456", "hashed_code")).thenReturn(true);

        ContractDto dto = signingService.verifySignature(
                contractId,
                customer.getId(),
                "123456",
                new ContractSigningService.SignatureContext("10.0.0.1", "Mozilla/5.0"));

        assertEquals(ContractStatus.CUSTOMER_SIGNED, dto.status());
        assertNotNull(dto.customerSignedAt());
        assertNotNull(v.getVerifiedAt());
        assertEquals("10.0.0.1", v.getIpAddress());
        assertEquals("Mozilla/5.0", v.getUserAgent());
        verify(historyService).signed(contract, customer.getId());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void verify_secondSignature_fullySigned_buildsSignedCopy() {
        contract.setStatus(ContractStatus.CUSTOMER_SIGNED);
        contract.setCustomerSignedAt(OffsetDateTime.now());
        pending(brigade, 2);
        when(passwordEncoder.matches("123456", "hashed_code")).thenReturn(true);

        ContractDto dto = signingService.verifySignature(contractId, brigade.getId(), "123456");

        assertEquals(ContractStatus.FULLY_SIGNED, dto.status());
        verify(eventPublisher).publishEvent(any(ContractPdfEvent.class));
    }

    @Test
    void verify_codeFromOldRevision_rejected() {
        // K-6: the contract was reopened and approved again after the code was sent
        pending(customer, 1);
        when(passwordEncoder.matches("123456", "hashed_code")).thenReturn(true);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> signingService.verifySignature(contractId, customer.getId(), "123456"));
        assertEquals(ErrorCode.CONTRACT_CHANGED, ex.getErrorCode());
        assertNull(contract.getCustomerSignedAt());
    }

    @Test
    void verify_afterReopen_notSignable() {
        pending(customer, 2);
        contract.returnToNegotiation();

        BusinessException ex = assertThrows(
                BusinessException.class, () -> signingService.verifySignature(contractId, customer.getId(), "123456"));
        assertEquals(ErrorCode.CONTRACT_NOT_SIGNABLE, ex.getErrorCode());
    }

    @Test
    void verify_wrongCode_countsAttempt() {
        SmsVerification v = pending(customer, 2);
        when(passwordEncoder.matches("000000", "hashed_code")).thenReturn(false);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> signingService.verifySignature(contractId, customer.getId(), "000000"));
        assertEquals(ErrorCode.SMS_CODE_INVALID, ex.getErrorCode());
        assertEquals(1, v.getAttempts());
    }

    @Test
    void verify_expired() {
        SmsVerification v = pending(customer, 2);
        v.setExpiresAt(OffsetDateTime.now().minusMinutes(1));

        BusinessException ex = assertThrows(
                BusinessException.class, () -> signingService.verifySignature(contractId, customer.getId(), "123456"));
        assertEquals(ErrorCode.SMS_CODE_EXPIRED, ex.getErrorCode());
    }

    @Test
    void verify_tooManyAttempts() {
        SmsVerification v = pending(customer, 2);
        v.setAttempts(3);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> signingService.verifySignature(contractId, customer.getId(), "123456"));
        assertEquals(ErrorCode.SMS_TOO_MANY_ATTEMPTS, ex.getErrorCode());
    }

    @Test
    void verify_success_confirmsUnverifiedPhone() {
        pending(customer, 2);
        when(passwordEncoder.matches("123456", "hashed_code")).thenReturn(true);

        signingService.verifySignature(contractId, customer.getId(), "123456");

        assertNotNull(customer.getPhoneVerifiedAt());
        verify(userRepository).save(customer);
    }

    @Test
    void verify_success_keepsAlreadyConfirmedPhone() {
        OffsetDateTime confirmed = OffsetDateTime.now().minusDays(3);
        customer.setPhoneVerifiedAt(confirmed);
        pending(customer, 2);
        when(passwordEncoder.matches("123456", "hashed_code")).thenReturn(true);

        signingService.verifySignature(contractId, customer.getId(), "123456");

        assertEquals(confirmed, customer.getPhoneVerifiedAt());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void verify_codeSentToAnotherNumber_rejected_attemptsNotCounted() {
        SmsVerification v = pending(customer, 2);
        v.setPhone("+77003333333"); // the code went to a number that is no longer on the account
        when(passwordEncoder.matches("123456", "hashed_code")).thenReturn(true);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> signingService.verifySignature(contractId, customer.getId(), "123456"));

        assertEquals(ErrorCode.SMS_CODE_EXPIRED, ex.getErrorCode());
        assertEquals(0, v.getAttempts());
        assertNull(v.getVerifiedAt());
        assertNull(customer.getPhoneVerifiedAt());
        assertNull(contract.getCustomerSignedAt());
    }

    @Test
    void verify_codeExpiredByPhoneChange_rejected() {
        // a phone change expires the unused codes (expiresAt = change time)
        SmsVerification v = pending(customer, 2);
        v.setPhone("+77003333333");
        v.setExpiresAt(OffsetDateTime.now().minusSeconds(1));
        when(passwordEncoder.matches("123456", "hashed_code")).thenReturn(true);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> signingService.verifySignature(contractId, customer.getId(), "123456"));
        assertEquals(ErrorCode.SMS_CODE_EXPIRED, ex.getErrorCode());
        assertNull(contract.getCustomerSignedAt());
    }

    @Test
    void verify_noPendingCode() {
        when(smsVerificationRepository.findFirstByContractIdAndUserIdAndVerifiedAtIsNullOrderByCreatedAtDesc(
                        contractId, customer.getId()))
                .thenReturn(Optional.empty());

        BusinessException ex = assertThrows(
                BusinessException.class, () -> signingService.verifySignature(contractId, customer.getId(), "123456"));
        assertEquals(ErrorCode.SMS_CODE_INVALID, ex.getErrorCode());
    }
}
