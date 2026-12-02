package kz.stroycheck.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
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
import kz.stroycheck.exception.DataIntegrityConstraints;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.UserIdentityRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.AuthRateLimiter;
import kz.stroycheck.security.AuthTokenIssuer;
import kz.stroycheck.security.TokenHashUtil;
import kz.stroycheck.service.google.GoogleIdentity;
import kz.stroycheck.service.google.GoogleOAuthClient;
import kz.stroycheck.util.AfterCommit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sign-in, sign-up, linking and unlinking of Google accounts (TZ-5, part B).
 * <p>
 * A Google identity is matched by {@code sub} first, then by email (auto-link with the safeguards of
 * section 9.3 of the spec), otherwise the user completes a profile and gets an account without a password.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GoogleAuthService {

    private static final String TICKET_KEY_PREFIX = "google_signup:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final GoogleAuthProperties properties;
    private final GoogleOAuthClient googleClient;
    private final UserRepository userRepository;
    private final UserIdentityRepository identityRepository;
    private final BrigadeRepository brigadeRepository;
    private final AuthTokenIssuer tokenIssuer;
    private final AuthRateLimiter rateLimiter;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final EmailService emailService;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    /** Data kept in Redis between the Google sign-in and the profile step. */
    record SignupTicket(String sub, String email, String name) {}

    public AuthProvidersDto providers() {
        boolean enabled = properties.isEnabled();
        return new AuthProvidersDto(new AuthProvidersDto.Google(
                enabled, enabled ? properties.getClientId() : null, properties.isStub() ? "stub" : "google"));
    }

    /**
     * Sign in with Google, auto-linking by email or asking for the profile of a new user.
     * The calls to Google run before the transaction, so no DB connection is held while waiting for them.
     */
    public GoogleAuthResult authenticate(GoogleCodeRequest request, String clientIp) {
        requireEnabled();
        rateLimiter.checkGoogle(clientIp);
        GoogleIdentity google = exchange(request);
        return inTransaction(() -> authenticateInTransaction(google));
    }

    private GoogleAuthResult authenticateInTransaction(GoogleIdentity google) {
        String email = normalizeEmail(google.email());
        OffsetDateTime now = OffsetDateTime.now(clock);

        Optional<UserIdentity> existing =
                identityRepository.findByProviderAndSubject(IdentityProvider.GOOGLE, google.subject());
        if (existing.isPresent()) {
            UserIdentity identity = existing.get();
            User user = identity.getUser();
            checkCanSignIn(user);
            identity.setEmail(email);
            identity.setLastLoginAt(now);
            identityRepository.save(identity);
            log.info("Google sign-in: userId={}", user.getId());
            return GoogleAuthResult.authenticated(tokenIssuer.issue(user));
        }

        Optional<User> byEmail = findByEmail(email);
        if (byEmail.isPresent()) {
            // Phone, name and city of an account with an unconfirmed email could have been entered by a stranger.
            boolean profileReviewRequired = !Boolean.TRUE.equals(byEmail.get().getIsEmailVerified());
            User user = autoLink(byEmail.get(), google.subject(), email, now);
            return GoogleAuthResult.authenticated(tokenIssuer.issue(user), profileReviewRequired);
        }

        String ticket = createTicket(new SignupTicket(google.subject(), email, google.name()));
        return GoogleAuthResult.profileRequired(
                ticket, new GoogleAuthResult.Prefill(email, google.name() == null ? "" : google.name()));
    }

    /** Profile step of the sign-up: creates the user from the ticket and signs them in. */
    public AuthResponse complete(GoogleCompleteRequest request, String clientIp) {
        requireEnabled();
        rateLimiter.checkRegister(clientIp);
        if (request.role() == UserRole.ADMIN) {
            throw new BusinessException(ErrorCode.GENERAL_FORBIDDEN, "Administrator registration is forbidden");
        }
        return inTransaction(() -> completeInTransaction(request));
    }

    private AuthResponse completeInTransaction(GoogleCompleteRequest request) {
        String ticketKey = ticketKey(request.signupTicket());
        SignupTicket ticket = readTicket(redisTemplate.opsForValue().get(ticketKey));
        if (ticket == null) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_TICKET_EXPIRED);
        }

        // The ticket stays valid while the user fixes the phone: it is consumed only after the user is created.
        if (findByEmail(ticket.email()).isPresent()) {
            throw new BusinessException(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS);
        }
        if (userRepository.existsByPhone(request.phone())) {
            throw new BusinessException(ErrorCode.AUTH_PHONE_ALREADY_EXISTS);
        }
        if (identityRepository
                .findByProviderAndSubject(IdentityProvider.GOOGLE, ticket.sub())
                .isPresent()) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_ALREADY_USED);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        User user = userRepository.saveAndFlush(User.builder()
                .email(ticket.email())
                .phone(request.phone())
                .passwordHash(null)
                .role(request.role())
                .fullName(request.fullName())
                .city(request.city())
                .isEmailVerified(true)
                .build());
        if (request.role() == UserRole.BRIGADE) {
            brigadeRepository.save(BrigadeProfile.builder().user(user).build());
        }
        identityRepository.saveAndFlush(newIdentity(user, ticket.sub(), ticket.email(), now));

        // One-time: of two parallel requests with the same ticket only one gets the value.
        if (redisTemplate.opsForValue().getAndDelete(ticketKey) == null) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_TICKET_EXPIRED);
        }
        log.info("User registered through Google: id={}, role={}", user.getId(), user.getRole());
        return tokenIssuer.issue(user);
    }

    @Transactional(readOnly = true)
    public GoogleLinkStatus status(UUID userId) {
        requireEnabled();
        User user = loadUser(userId);
        return statusOf(user, identityRepository.findByUserIdAndProvider(userId, IdentityProvider.GOOGLE));
    }

    /** Link Google to the current account. The Google email may differ from the account email. */
    public GoogleLinkStatus link(UUID userId, GoogleCodeRequest request, String clientIp) {
        requireEnabled();
        rateLimiter.checkGoogle(clientIp);
        GoogleIdentity google = exchange(request);
        return inTransaction(() -> linkInTransaction(userId, google));
    }

    private GoogleLinkStatus linkInTransaction(UUID userId, GoogleIdentity google) {
        String email = normalizeEmail(google.email());

        User user = loadUser(userId);
        if (user.getRole() == UserRole.ADMIN) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_NOT_ALLOWED);
        }
        if (identityRepository.existsByUserIdAndProvider(userId, IdentityProvider.GOOGLE)) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_ALREADY_LINKED);
        }
        if (identityRepository
                .findByProviderAndSubject(IdentityProvider.GOOGLE, google.subject())
                .isPresent()) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_ALREADY_USED);
        }

        UserIdentity identity =
                identityRepository.saveAndFlush(newIdentity(user, google.subject(), email, OffsetDateTime.now(clock)));
        log.info("Google linked: userId={}", userId);
        sendMailAfterCommit(
                user,
                "Вход через Google подключён",
                "К вашему аккаунту StroyCheck KZ привязан вход через Google (" + email
                        + "). Если это не вы, напишите в поддержку.");
        return statusOf(user, Optional.of(identity));
    }

    /** Unlink Google; only if the account has a password, so the user does not lose the only way to sign in. */
    @Transactional
    public GoogleLinkStatus unlink(UUID userId) {
        requireEnabled();
        User user = loadUser(userId);
        Optional<UserIdentity> identity = identityRepository.findByUserIdAndProvider(userId, IdentityProvider.GOOGLE);
        if (identity.isEmpty()) {
            return statusOf(user, identity);
        }
        if (user.getPasswordHash() == null) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_UNLINK_NO_PASSWORD);
        }
        identityRepository.delete(identity.get());
        log.info("Google unlinked: userId={}", userId);
        sendMailAfterCommit(
                user,
                "Вход через Google отключён",
                "От вашего аккаунта StroyCheck KZ отвязан вход через Google. Если это не вы, напишите в поддержку.");
        return statusOf(user, Optional.empty());
    }

    // ── helpers ──────────────────────────────────────────────

    /**
     * Runs the DB work in a transaction. A violated unique index surfaces here, after the rollback, and is turned
     * into the matching business error; other integrity violations are rethrown as is.
     */
    private <T> T inTransaction(Supplier<T> work) {
        try {
            return transactionTemplate.execute(status -> work.get());
        } catch (DataIntegrityViolationException e) {
            throw translate(e);
        }
    }

    private RuntimeException translate(DataIntegrityViolationException e) {
        String constraint = DataIntegrityConstraints.violatedConstraint(e).orElse("");
        return switch (constraint) {
            case "uq_user_identities_subject" -> new BusinessException(ErrorCode.AUTH_GOOGLE_ALREADY_USED);
            case "uq_user_identities_user_provider" -> new BusinessException(ErrorCode.AUTH_GOOGLE_ALREADY_LINKED);
            case "users_email_key" -> new BusinessException(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS);
            case "users_phone_key" -> new BusinessException(ErrorCode.AUTH_PHONE_ALREADY_EXISTS);
            default -> e;
        };
    }

    /** Case-insensitive lookup; several accounts differing only by case cannot be matched safely. */
    private Optional<User> findByEmail(String email) {
        List<User> users = userRepository.findAllByEmailIgnoreCase(email);
        if (users.size() > 1) {
            log.warn(
                    "Several accounts match a Google email ignoring case: count={}, userIds={}",
                    users.size(),
                    users.stream().map(User::getId).toList());
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_NOT_ALLOWED);
        }
        return users.stream().findFirst();
    }

    private void requireEnabled() {
        if (!properties.isEnabled()) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_DISABLED);
        }
    }

    /** Checks the redirect URI, exchanges the code and requires a verified Google email. */
    private GoogleIdentity exchange(GoogleCodeRequest request) {
        if (!properties.getRedirectUris().contains(request.redirectUri())) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_INVALID_REDIRECT);
        }
        GoogleIdentity google =
                googleClient.exchange(request.code(), request.codeVerifier(), request.redirectUri(), request.nonce());
        if (!google.emailVerified()) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_EMAIL_NOT_VERIFIED);
        }
        return google;
    }

    private void checkCanSignIn(User user) {
        if (user.getRole() == UserRole.ADMIN) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_NOT_ALLOWED);
        }
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new BusinessException(ErrorCode.AUTH_ACCOUNT_DISABLED);
        }
    }

    /**
     * Link by email (spec 9.3). If the account email was never verified, the password could have been set by
     * someone else (pre-hijacking): the password is dropped and every session is revoked.
     */
    private User autoLink(User user, String subject, String email, OffsetDateTime now) {
        checkCanSignIn(user);
        if (identityRepository.existsByUserIdAndProvider(user.getId(), IdentityProvider.GOOGLE)) {
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_ALREADY_LINKED);
        }
        boolean emailWasVerified = Boolean.TRUE.equals(user.getIsEmailVerified());
        if (!emailWasVerified) {
            user.setPasswordHash(null);
            user.setIsEmailVerified(true);
            user = userRepository.save(user);
            tokenIssuer.revokeAll(user.getId());
        }
        UserIdentity identity = newIdentity(user, subject, email, now);
        identity.setLastLoginAt(now);
        identityRepository.saveAndFlush(identity);
        log.info("Google auto-linked: userId={}, emailWasVerified={}", user.getId(), emailWasVerified);

        String body = "К вашему аккаунту StroyCheck KZ привязан вход через Google (" + email
                + "). Если это не вы, напишите в поддержку.";
        if (!emailWasVerified) {
            body += " Вход по паролю отключён, входите через Google.";
        }
        sendMailAfterCommit(user, "Вход через Google подключён", body);
        return user;
    }

    private UserIdentity newIdentity(User user, String subject, String email, OffsetDateTime now) {
        return UserIdentity.builder()
                .user(user)
                .provider(IdentityProvider.GOOGLE)
                .subject(subject)
                .email(email)
                .linkedAt(now)
                .build();
    }

    private GoogleLinkStatus statusOf(User user, Optional<UserIdentity> identity) {
        boolean hasPassword = user.getPasswordHash() != null;
        return identity.map(i -> new GoogleLinkStatus(true, i.getEmail(), i.getLinkedAt(), hasPassword))
                .orElseGet(() -> new GoogleLinkStatus(false, null, null, hasPassword));
    }

    private User loadUser(UUID userId) {
        return userRepository.findById(userId).orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private void sendMailAfterCommit(User user, String subject, String body) {
        String to = user.getEmail();
        AfterCommit.run(() -> {
            try {
                emailService.sendEmail(to, subject, body);
            } catch (Exception e) {
                log.error("Failed to send Google notification to user {}: {}", user.getId(), e.getMessage());
            }
        });
    }

    private String createTicket(SignupTicket data) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        try {
            redisTemplate
                    .opsForValue()
                    .set(ticketKey(ticket), objectMapper.writeValueAsString(data), properties.getSignupTicketTtl());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize signup ticket", e);
        }
        return ticket;
    }

    private SignupTicket readTicket(String json) {
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readValue(json, SignupTicket.class);
        } catch (JsonProcessingException e) {
            log.warn("Corrupted Google signup ticket in Redis");
            return null;
        }
    }

    private static String ticketKey(String ticket) {
        return TICKET_KEY_PREFIX + TokenHashUtil.sha256Hex(ticket);
    }
}
