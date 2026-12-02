package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.GoogleAuthProperties;
import kz.stroycheck.dto.AuthProvidersDto;
import kz.stroycheck.dto.AuthResponse;
import kz.stroycheck.dto.GoogleAuthResult;
import kz.stroycheck.dto.GoogleCodeRequest;
import kz.stroycheck.dto.GoogleCompleteRequest;
import kz.stroycheck.dto.GoogleLinkStatus;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.IdentityProvider;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserIdentity;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.UserIdentityRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.AuthRateLimiter;
import kz.stroycheck.security.AuthTokenIssuer;
import kz.stroycheck.security.TokenHashUtil;
import kz.stroycheck.service.google.GoogleIdentity;
import kz.stroycheck.service.google.GoogleOAuthClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
class GoogleAuthServiceTest {

    private static final String REDIRECT = "http://localhost:3000/auth/google/callback";
    private static final String IP = "10.0.0.1";

    @Mock
    private GoogleOAuthClient googleClient;

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserIdentityRepository identityRepository;

    @Mock
    private BrigadeRepository brigadeRepository;

    @Mock
    private AuthTokenIssuer tokenIssuer;

    @Mock
    private AuthRateLimiter rateLimiter;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Mock
    private EmailService emailService;

    @Mock
    private TransactionTemplate transactionTemplate;

    private GoogleAuthProperties properties;
    private GoogleAuthService service;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final UUID userId = UUID.randomUUID();
    private User user;
    private final GoogleCodeRequest codeRequest = new GoogleCodeRequest("code", "verifier", REDIRECT, "nonce");
    private final GoogleIdentity google = new GoogleIdentity("sub-1", "Ivan@Gmail.com", true, "Ivan Petrov");
    private final AuthResponse tokens = new AuthResponse("access", "refresh", null);

    @BeforeEach
    void setUp() {
        lenient().when(transactionTemplate.execute(any())).thenAnswer(inv -> {
            return ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null);
        });
        properties = new GoogleAuthProperties();
        properties.setEnabled(true);
        properties.setProvider("google");
        properties.setClientId("client-id");
        properties.setRedirectUris(List.of(REDIRECT));
        properties.setSignupTicketTtl(Duration.ofMinutes(15));

        service = new GoogleAuthService(
                properties,
                googleClient,
                userRepository,
                identityRepository,
                brigadeRepository,
                tokenIssuer,
                rateLimiter,
                redisTemplate,
                objectMapper,
                emailService,
                Clock.fixed(Instant.parse("2026-11-26T10:00:00Z"), ZoneOffset.UTC),
                transactionTemplate);

        user = User.builder()
                .email("ivan@gmail.com")
                .phone("+77001234567")
                .passwordHash("hash")
                .role(UserRole.CUSTOMER)
                .fullName("Ivan")
                .isActive(true)
                .isEmailVerified(true)
                .build();
        user.setId(userId);
    }

    private void googleReturns(GoogleIdentity identity) {
        when(googleClient.exchange("code", "verifier", REDIRECT, "nonce")).thenReturn(identity);
    }

    private UserIdentity identityOf(User owner, String subject) {
        return UserIdentity.builder()
                .user(owner)
                .provider(IdentityProvider.GOOGLE)
                .subject(subject)
                .email("old@gmail.com")
                .linkedAt(java.time.OffsetDateTime.parse("2026-01-01T00:00:00Z"))
                .build();
    }

    private static void assertCode(ErrorCode expected, Runnable action) {
        BusinessException e = assertThrows(BusinessException.class, action::run);
        assertEquals(expected, e.getErrorCode());
    }

    // ── providers / disabled ─────────────────────────────────

    @Test
    void providers_Enabled() {
        AuthProvidersDto dto = service.providers();

        assertTrue(dto.google().enabled());
        assertEquals("client-id", dto.google().clientId());
        assertEquals("google", dto.google().mode());
    }

    @Test
    void providers_DisabledHidesClientId() {
        properties.setEnabled(false);
        properties.setProvider("stub");

        AuthProvidersDto dto = service.providers();

        assertFalse(dto.google().enabled());
        assertNull(dto.google().clientId());
        assertEquals("stub", dto.google().mode());
    }

    @Test
    void disabled_AllEndpointsAnswerDisabled() {
        properties.setEnabled(false);
        GoogleCompleteRequest complete =
                new GoogleCompleteRequest("t", UserRole.CUSTOMER, "+77001234567", "Ivan", "Almaty", true);

        assertCode(ErrorCode.AUTH_GOOGLE_DISABLED, () -> service.authenticate(codeRequest, IP));
        assertCode(ErrorCode.AUTH_GOOGLE_DISABLED, () -> service.complete(complete, IP));
        assertCode(ErrorCode.AUTH_GOOGLE_DISABLED, () -> service.status(userId));
        assertCode(ErrorCode.AUTH_GOOGLE_DISABLED, () -> service.link(userId, codeRequest, IP));
        assertCode(ErrorCode.AUTH_GOOGLE_DISABLED, () -> service.unlink(userId));
        verifyNoInteractions(googleClient);
    }

    // ── authenticate: checks of the Google answer ────────────

    @Test
    void authenticate_UnknownRedirectUri() {
        GoogleCodeRequest bad = new GoogleCodeRequest("code", "verifier", "http://evil.example/cb", "nonce");

        assertCode(ErrorCode.AUTH_GOOGLE_INVALID_REDIRECT, () -> service.authenticate(bad, IP));
        verify(rateLimiter).checkGoogle(IP);
        verifyNoInteractions(googleClient);
    }

    @Test
    void authenticate_EmailNotVerified() {
        googleReturns(new GoogleIdentity("sub-1", "ivan@gmail.com", false, null));

        assertCode(ErrorCode.AUTH_GOOGLE_EMAIL_NOT_VERIFIED, () -> service.authenticate(codeRequest, IP));
        verifyNoInteractions(identityRepository, userRepository);
    }

    @Test
    void authenticate_RateLimitIsApplied() {
        doThrow(new BusinessException(ErrorCode.GENERAL_RATE_LIMIT))
                .when(rateLimiter)
                .checkGoogle(IP);

        assertCode(ErrorCode.GENERAL_RATE_LIMIT, () -> service.authenticate(codeRequest, IP));
        verifyNoInteractions(googleClient);
    }

    // ── authenticate: existing identity ──────────────────────

    @Test
    void authenticate_ExistingIdentity_SignsInAndUpdatesEmail() {
        googleReturns(google);
        UserIdentity identity = identityOf(user, "sub-1");
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.of(identity));
        when(tokenIssuer.issue(user)).thenReturn(tokens);

        GoogleAuthResult result = service.authenticate(codeRequest, IP);

        assertEquals(GoogleAuthResult.Status.AUTHENTICATED, result.status());
        assertEquals("access", result.accessToken());
        assertEquals("refresh", result.refreshToken());
        assertNull(result.signupTicket());
        assertNull(result.prefill());
        assertEquals("ivan@gmail.com", identity.getEmail());
        assertEquals(java.time.OffsetDateTime.parse("2026-11-26T10:00:00Z"), identity.getLastLoginAt());
        verify(identityRepository).save(identity);
        verifyNoInteractions(emailService);
    }

    @Test
    void authenticate_ExistingIdentity_BlockedUser() {
        googleReturns(google);
        user.setIsActive(false);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.of(identityOf(user, "sub-1")));

        assertCode(ErrorCode.AUTH_ACCOUNT_DISABLED, () -> service.authenticate(codeRequest, IP));
        verify(tokenIssuer, never()).issue(any());
    }

    @Test
    void authenticate_ExistingIdentity_AdminIsRejected() {
        googleReturns(google);
        user.setRole(UserRole.ADMIN);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.of(identityOf(user, "sub-1")));

        assertCode(ErrorCode.AUTH_GOOGLE_NOT_ALLOWED, () -> service.authenticate(codeRequest, IP));
    }

    // ── authenticate: auto-link by email ─────────────────────

    @Test
    void autoLink_VerifiedEmail_KeepsPassword() {
        googleReturns(google);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(false);
        when(tokenIssuer.issue(user)).thenReturn(tokens);

        GoogleAuthResult result = service.authenticate(codeRequest, IP);

        assertEquals(GoogleAuthResult.Status.AUTHENTICATED, result.status());
        assertFalse(result.profileReviewRequired());
        assertEquals("hash", user.getPasswordHash());
        ArgumentCaptor<UserIdentity> saved = ArgumentCaptor.forClass(UserIdentity.class);
        verify(identityRepository).saveAndFlush(saved.capture());
        assertEquals("sub-1", saved.getValue().getSubject());
        assertEquals("ivan@gmail.com", saved.getValue().getEmail());
        verify(tokenIssuer, never()).revokeAll(any());
        verify(userRepository, never()).save(any());
        verify(emailService)
                .sendEmail(eq("ivan@gmail.com"), anyString(), argThatContains("привязан вход через Google"));
    }

    @Test
    void autoLink_UnverifiedEmail_DropsPasswordAndRevokesSessions() {
        googleReturns(google);
        user.setIsEmailVerified(false);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(false);
        when(userRepository.save(user)).thenReturn(user);
        when(tokenIssuer.issue(user)).thenReturn(tokens);

        GoogleAuthResult result = service.authenticate(codeRequest, IP);

        assertTrue(result.profileReviewRequired());
        assertNull(user.getPasswordHash());
        assertTrue(user.getIsEmailVerified());
        var order = inOrder(tokenIssuer);
        order.verify(tokenIssuer).revokeAll(userId);
        order.verify(tokenIssuer).issue(user);
        verify(emailService).sendEmail(eq("ivan@gmail.com"), anyString(), argThatContains("Вход по паролю отключён"));
    }

    @Test
    void autoLink_OtherGoogleAccountAlreadyLinked() {
        googleReturns(google);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(true);

        assertCode(ErrorCode.AUTH_GOOGLE_ALREADY_LINKED, () -> service.authenticate(codeRequest, IP));
        verify(identityRepository, never()).saveAndFlush(any());
    }

    @Test
    void autoLink_Admin() {
        googleReturns(google);
        user.setRole(UserRole.ADMIN);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of(user));

        assertCode(ErrorCode.AUTH_GOOGLE_NOT_ALLOWED, () -> service.authenticate(codeRequest, IP));
        verify(identityRepository, never()).saveAndFlush(any());
    }

    @Test
    void autoLink_BlockedUser() {
        googleReturns(google);
        user.setIsActive(false);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of(user));

        assertCode(ErrorCode.AUTH_ACCOUNT_DISABLED, () -> service.authenticate(codeRequest, IP));
        verify(identityRepository, never()).saveAndFlush(any());
    }

    @Test
    void autoLink_MailFailureDoesNotBreakSignIn() {
        googleReturns(google);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(false);
        when(tokenIssuer.issue(user)).thenReturn(tokens);
        doThrow(new RuntimeException("SMTP down")).when(emailService).sendEmail(anyString(), anyString(), anyString());

        assertEquals(
                GoogleAuthResult.Status.AUTHENTICATED,
                service.authenticate(codeRequest, IP).status());
    }

    // ── authenticate: new user ───────────────────────────────

    @Test
    void newUser_ProfileRequiredWithTicketInRedis() {
        googleReturns(google);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of());
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        GoogleAuthResult result = service.authenticate(codeRequest, IP);

        assertEquals(GoogleAuthResult.Status.PROFILE_REQUIRED, result.status());
        assertNull(result.accessToken());
        assertNull(result.user());
        assertEquals("ivan@gmail.com", result.prefill().email());
        assertEquals("Ivan Petrov", result.prefill().fullName());
        assertNotNull(result.signupTicket());
        // 32 random bytes in base64url without padding
        assertEquals(43, result.signupTicket().length());
        ArgumentCaptor<String> value = ArgumentCaptor.forClass(String.class);
        verify(valueOps)
                .set(
                        eq("google_signup:" + TokenHashUtil.sha256Hex(result.signupTicket())),
                        value.capture(),
                        eq(Duration.ofMinutes(15)));
        assertTrue(value.getValue().contains("sub-1"));
        assertTrue(value.getValue().contains("ivan@gmail.com"));
        verifyNoInteractions(tokenIssuer);
    }

    // ── complete ─────────────────────────────────────────────

    private static final String TICKET = "ticket-value";
    private static final String TICKET_KEY = "google_signup:" + TokenHashUtil.sha256Hex(TICKET);
    private static final String TICKET_JSON = "{\"sub\":\"sub-1\",\"email\":\"ivan@gmail.com\",\"name\":\"Ivan\"}";

    private GoogleCompleteRequest completeRequest(UserRole role) {
        return new GoogleCompleteRequest(TICKET, role, "+77009998877", "Ivan Petrov", "Almaty", true);
    }

    private void ticketIs(String json) {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(TICKET_KEY)).thenReturn(json);
    }

    private void persistedUserGetsId() {
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> {
            User saved = inv.getArgument(0);
            saved.setId(userId);
            return saved;
        });
    }

    @Test
    void complete_Customer() {
        ticketIs(TICKET_JSON);
        persistedUserGetsId();
        when(valueOps.getAndDelete(TICKET_KEY)).thenReturn(TICKET_JSON);
        when(tokenIssuer.issue(any(User.class))).thenReturn(tokens);

        AuthResponse response = service.complete(completeRequest(UserRole.CUSTOMER), IP);

        assertEquals("access", response.accessToken());
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(saved.capture());
        User created = saved.getValue();
        assertEquals("ivan@gmail.com", created.getEmail());
        assertEquals("+77009998877", created.getPhone());
        assertNull(created.getPasswordHash());
        assertTrue(created.getIsEmailVerified());
        assertEquals(UserRole.CUSTOMER, created.getRole());
        verify(brigadeRepository, never()).save(any());
        ArgumentCaptor<UserIdentity> identity = ArgumentCaptor.forClass(UserIdentity.class);
        verify(identityRepository).saveAndFlush(identity.capture());
        assertEquals("sub-1", identity.getValue().getSubject());
        assertEquals(IdentityProvider.GOOGLE, identity.getValue().getProvider());
        verify(rateLimiter).checkRegister(IP);
        verifyNoInteractions(emailService);
    }

    @Test
    void complete_BrigadeCreatesEmptyProfile() {
        ticketIs(TICKET_JSON);
        persistedUserGetsId();
        when(valueOps.getAndDelete(TICKET_KEY)).thenReturn(TICKET_JSON);
        when(tokenIssuer.issue(any(User.class))).thenReturn(tokens);

        service.complete(completeRequest(UserRole.BRIGADE), IP);

        ArgumentCaptor<BrigadeProfile> profile = ArgumentCaptor.forClass(BrigadeProfile.class);
        verify(brigadeRepository).save(profile.capture());
        assertEquals(userId, profile.getValue().getUser().getId());
    }

    @Test
    void complete_TicketExpired() {
        ticketIs(null);

        assertCode(
                ErrorCode.AUTH_GOOGLE_TICKET_EXPIRED, () -> service.complete(completeRequest(UserRole.CUSTOMER), IP));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void complete_TicketAlreadyConsumedByParallelRequest() {
        ticketIs(TICKET_JSON);
        persistedUserGetsId();
        when(valueOps.getAndDelete(TICKET_KEY)).thenReturn(null);

        assertCode(
                ErrorCode.AUTH_GOOGLE_TICKET_EXPIRED, () -> service.complete(completeRequest(UserRole.CUSTOMER), IP));
        verify(tokenIssuer, never()).issue(any());
    }

    @Test
    void complete_PhoneTaken_TicketIsKept() {
        ticketIs(TICKET_JSON);
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of());
        when(userRepository.existsByPhone("+77009998877")).thenReturn(true);

        assertCode(ErrorCode.AUTH_PHONE_ALREADY_EXISTS, () -> service.complete(completeRequest(UserRole.CUSTOMER), IP));
        verify(valueOps, never()).getAndDelete(anyString());
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void complete_EmailTakenMeanwhile() {
        ticketIs(TICKET_JSON);
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of(user));

        assertCode(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS, () -> service.complete(completeRequest(UserRole.CUSTOMER), IP));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void complete_AdminRoleIsForbidden() {
        assertCode(ErrorCode.GENERAL_FORBIDDEN, () -> service.complete(completeRequest(UserRole.ADMIN), IP));
        verifyNoInteractions(redisTemplate, userRepository);
    }

    @Test
    void complete_CorruptedTicketIsTreatedAsExpired() {
        ticketIs("not json");

        assertCode(
                ErrorCode.AUTH_GOOGLE_TICKET_EXPIRED, () -> service.complete(completeRequest(UserRole.CUSTOMER), IP));
    }

    // ── transactions, races, duplicates ──────────────────────

    private void identityFlushFails(String constraint) {
        when(identityRepository.saveAndFlush(any(UserIdentity.class))).thenThrow(uniqueViolation(constraint));
    }

    private static DataIntegrityViolationException uniqueViolation(String constraint) {
        return new DataIntegrityViolationException(
                "could not execute statement; duplicate key value violates unique constraint \"" + constraint + "\"");
    }

    @Test
    void authenticate_GoogleIsCalledBeforeTransactionAndNotInsideIt() {
        googleReturns(google);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of());
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        service.authenticate(codeRequest, IP);

        var order = inOrder(rateLimiter, googleClient, transactionTemplate);
        order.verify(rateLimiter).checkGoogle(IP);
        order.verify(googleClient).exchange("code", "verifier", REDIRECT, "nonce");
        order.verify(transactionTemplate).execute(any());
    }

    @Test
    void authenticate_EmailNotVerified_NoTransactionOpened() {
        googleReturns(new GoogleIdentity("sub-1", "ivan@gmail.com", false, "Ivan"));

        assertCode(ErrorCode.AUTH_GOOGLE_EMAIL_NOT_VERIFIED, () -> service.authenticate(codeRequest, IP));
        verifyNoInteractions(transactionTemplate);
    }

    @Test
    void link_GoogleIsCalledBeforeTransaction() {
        googleReturns(google);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(false);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(identityRepository.saveAndFlush(any(UserIdentity.class))).thenAnswer(i -> i.getArgument(0));

        service.link(userId, codeRequest, IP);

        var order = inOrder(googleClient, transactionTemplate);
        order.verify(googleClient).exchange("code", "verifier", REDIRECT, "nonce");
        order.verify(transactionTemplate).execute(any());
    }

    @Test
    void complete_RaceOnSubject_AlreadyUsed() {
        ticketIs(TICKET_JSON);
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of());
        persistedUserGetsId();
        identityFlushFails("uq_user_identities_subject");

        assertCode(ErrorCode.AUTH_GOOGLE_ALREADY_USED, () -> service.complete(completeRequest(UserRole.CUSTOMER), IP));
    }

    @Test
    void complete_RaceOnEmail() {
        ticketIs(TICKET_JSON);
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of());
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(uniqueViolation("users_email_key"));

        assertCode(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS, () -> service.complete(completeRequest(UserRole.CUSTOMER), IP));
    }

    @Test
    void complete_RaceOnPhone() {
        ticketIs(TICKET_JSON);
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of());
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(uniqueViolation("users_phone_key"));

        assertCode(ErrorCode.AUTH_PHONE_ALREADY_EXISTS, () -> service.complete(completeRequest(UserRole.CUSTOMER), IP));
    }

    @Test
    void link_RaceOnUserProvider_AlreadyLinked() {
        googleReturns(google);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(false);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        identityFlushFails("uq_user_identities_user_provider");

        assertCode(ErrorCode.AUTH_GOOGLE_ALREADY_LINKED, () -> service.link(userId, codeRequest, IP));
    }

    @Test
    void autoLink_RaceOnSubject_AlreadyUsed() {
        googleReturns(google);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(false);
        identityFlushFails("uq_user_identities_subject");

        assertCode(ErrorCode.AUTH_GOOGLE_ALREADY_USED, () -> service.authenticate(codeRequest, IP));
    }

    @Test
    void link_UnknownConstraintIsRethrownAsIs() {
        googleReturns(google);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(false);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        identityFlushFails("some_other_constraint");

        assertThrows(DataIntegrityViolationException.class, () -> service.link(userId, codeRequest, IP));
    }

    @Test
    void authenticate_EmailDuplicatesByCase_NotAllowed() {
        googleReturns(google);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        User second =
                User.builder().email("IVAN@gmail.com").role(UserRole.CUSTOMER).build();
        second.setId(UUID.randomUUID());
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of(user, second));

        assertCode(ErrorCode.AUTH_GOOGLE_NOT_ALLOWED, () -> service.authenticate(codeRequest, IP));
        verify(identityRepository, never()).saveAndFlush(any());
    }

    @Test
    void complete_EmailDuplicatesByCase_NotAllowed() {
        ticketIs(TICKET_JSON);
        User second =
                User.builder().email("IVAN@gmail.com").role(UserRole.CUSTOMER).build();
        second.setId(UUID.randomUUID());
        when(userRepository.findAllByEmailIgnoreCase("ivan@gmail.com")).thenReturn(List.of(user, second));

        assertCode(ErrorCode.AUTH_GOOGLE_NOT_ALLOWED, () -> service.complete(completeRequest(UserRole.CUSTOMER), IP));
    }

    // ── link / unlink / status ───────────────────────────────

    @Test
    void link_Success() {
        googleReturns(google);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(false);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(identityRepository.saveAndFlush(any(UserIdentity.class))).thenAnswer(inv -> inv.getArgument(0));

        GoogleLinkStatus status = service.link(userId, codeRequest, IP);

        assertTrue(status.linked());
        assertEquals("ivan@gmail.com", status.email());
        assertTrue(status.hasPassword());
        // the account email is not touched, even when Google reports another one
        assertEquals("ivan@gmail.com", user.getEmail());
        verify(emailService).sendEmail(eq("ivan@gmail.com"), anyString(), anyString());
    }

    @Test
    void link_GoogleEmailMayDiffer() {
        googleReturns(new GoogleIdentity("sub-1", "other@gmail.com", true, null));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(false);
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.empty());
        when(identityRepository.saveAndFlush(any(UserIdentity.class))).thenAnswer(inv -> inv.getArgument(0));

        GoogleLinkStatus status = service.link(userId, codeRequest, IP);

        assertEquals("other@gmail.com", status.email());
        assertEquals("ivan@gmail.com", user.getEmail());
    }

    @Test
    void link_SubjectBelongsToAnotherUser() {
        googleReturns(google);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(false);
        User other = User.builder().role(UserRole.CUSTOMER).build();
        other.setId(UUID.randomUUID());
        when(identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, "sub-1"))
                .thenReturn(Optional.of(identityOf(other, "sub-1")));

        assertCode(ErrorCode.AUTH_GOOGLE_ALREADY_USED, () -> service.link(userId, codeRequest, IP));
        verify(identityRepository, never()).saveAndFlush(any());
    }

    @Test
    void link_AccountAlreadyHasGoogle() {
        googleReturns(google);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(true);

        assertCode(ErrorCode.AUTH_GOOGLE_ALREADY_LINKED, () -> service.link(userId, codeRequest, IP));
    }

    @Test
    void link_AdminIsForbidden() {
        googleReturns(google);
        user.setRole(UserRole.ADMIN);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        assertCode(ErrorCode.AUTH_GOOGLE_NOT_ALLOWED, () -> service.link(userId, codeRequest, IP));
    }

    @Test
    void link_UnknownRedirectUri() {
        GoogleCodeRequest bad = new GoogleCodeRequest("code", "verifier", "http://evil.example/cb", "nonce");

        assertCode(ErrorCode.AUTH_GOOGLE_INVALID_REDIRECT, () -> service.link(userId, bad, IP));
        verify(rateLimiter).checkGoogle(IP);
    }

    @Test
    void unlink_WithPassword() {
        UserIdentity identity = identityOf(user, "sub-1");
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.findByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(Optional.of(identity));

        GoogleLinkStatus status = service.unlink(userId);

        assertFalse(status.linked());
        assertTrue(status.hasPassword());
        verify(identityRepository).delete(identity);
        verify(emailService).sendEmail(eq("ivan@gmail.com"), anyString(), anyString());
        verify(tokenIssuer, never()).revokeAll(any());
    }

    @Test
    void unlink_WithoutPassword() {
        user.setPasswordHash(null);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.findByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(Optional.of(identityOf(user, "sub-1")));

        assertCode(ErrorCode.AUTH_GOOGLE_UNLINK_NO_PASSWORD, () -> service.unlink(userId));
        verify(identityRepository, never()).delete(any());
        verifyNoInteractions(emailService);
    }

    @Test
    void unlink_NothingLinked() {
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.findByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(Optional.empty());

        assertFalse(service.unlink(userId).linked());
        verify(identityRepository, never()).delete(any());
    }

    @Test
    void status_Linked() {
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.findByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(Optional.of(identityOf(user, "sub-1")));

        GoogleLinkStatus status = service.status(userId);

        assertTrue(status.linked());
        assertEquals("old@gmail.com", status.email());
        assertNotNull(status.linkedAt());
        assertTrue(status.hasPassword());
    }

    @Test
    void status_NotLinkedWithoutPassword() {
        user.setPasswordHash(null);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(identityRepository.findByUserIdAndProvider(userId, IdentityProvider.GOOGLE))
                .thenReturn(Optional.empty());

        GoogleLinkStatus status = service.status(userId);

        assertFalse(status.linked());
        assertNull(status.email());
        assertFalse(status.hasPassword());
    }

    private static String argThatContains(String fragment) {
        return org.mockito.ArgumentMatchers.argThat(s -> s != null && s.contains(fragment));
    }
}
