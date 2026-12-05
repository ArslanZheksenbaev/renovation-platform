package kz.stroycheck.service;

import java.time.Duration;
import java.util.UUID;
import kz.stroycheck.dto.AuthResponse;
import kz.stroycheck.dto.LoginRequest;
import kz.stroycheck.dto.RefreshTokenRequest;
import kz.stroycheck.dto.RegisterRequest;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.AuthRateLimiter;
import kz.stroycheck.security.AuthTokenIssuer;
import kz.stroycheck.security.TokenHashUtil;
import kz.stroycheck.util.AfterCommit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service handling user authentication: registration, login, token refresh, and logout.
 * <p>
 * Refresh tokens are stored as SHA-256 hashes in Redis for indexed lookup.
 * Token rotation is enforced: each refresh invalidates the old token
 * and issues a new one.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final StringRedisTemplate redisTemplate;
    private final BrigadeRepository brigadeRepository;
    private final AuthenticationManager authenticationManager;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationService emailVerificationService;
    private final AuthTokenIssuer tokenIssuer;
    private final AuthRateLimiter rateLimiter;

    private static final int MAX_LOGIN_ATTEMPTS = 5;
    private static final Duration LOGIN_WINDOW = Duration.ofMinutes(15);

    /**
     * Register a new user. If role is BRIGADE, also creates an empty BrigadeProfile.
     */
    @Transactional
    public AuthResponse register(RegisterRequest request, String clientIp) {
        rateLimiter.checkRegister(clientIp);

        // Check email uniqueness
        if (userRepository.existsByEmail(request.email())) {
            throw new BusinessException(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS);
        }
        // Check phone uniqueness
        if (userRepository.existsByPhone(request.phone())) {
            throw new BusinessException(ErrorCode.AUTH_PHONE_ALREADY_EXISTS);
        }
        // Prevent self-registration as ADMIN
        if (request.role() == UserRole.ADMIN) {
            throw new BusinessException(ErrorCode.GENERAL_FORBIDDEN, "Administrator registration is forbidden");
        }

        User user = User.builder()
                .email(request.email())
                .phone(request.phone())
                .passwordHash(passwordEncoder.encode(request.password()))
                .role(request.role())
                .fullName(request.fullName())
                .city(request.city())
                .build();

        user = userRepository.save(user);
        log.info("User registered: id={}, role={}", user.getId(), user.getRole());

        // Auto-create BrigadeProfile for BRIGADE role
        if (request.role() == UserRole.BRIGADE) {
            BrigadeProfile profile = BrigadeProfile.builder().user(user).build();
            brigadeRepository.save(profile);
            log.info("BrigadeProfile created for user: {}", user.getId());
        }

        // Send the verification email only after the registration is committed. A mail failure inside this
        // transaction would mark it rollback-only, and the registration would fail with a 500 on commit.
        User registered = user;
        AfterCommit.run(() -> {
            try {
                emailVerificationService.sendVerificationEmail(registered);
            } catch (Exception e) {
                log.error("Failed to send verification email for user {}: {}", registered.getId(), e.getMessage());
            }
        });

        return tokenIssuer.issue(user);
    }

    /**
     * Authenticate user by email and password, returning access and refresh tokens.
     */
    @Transactional
    public AuthResponse login(LoginRequest request, String clientIp) {
        String rateLimitKey = "rate_limit:login:" + clientIp;
        rateLimiter.checkThreshold(
                rateLimitKey, MAX_LOGIN_ATTEMPTS, "Too many login attempts. Please try again later.");

        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.email(), request.password()));
        } catch (BadCredentialsException e) {
            rateLimiter.increment(rateLimitKey, LOGIN_WINDOW);
            throw new BusinessException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        }

        redisTemplate.delete(rateLimitKey);

        User user = userRepository
                .findByEmailAndIsActiveTrue(request.email())
                .orElseThrow(() -> new BusinessException(ErrorCode.AUTH_INVALID_CREDENTIALS));

        log.info("User logged in: id={}, role={}", user.getId(), user.getRole());
        return tokenIssuer.issue(user);
    }

    /**
     * Refresh access token using a valid refresh token.
     * Implements token rotation: old token is revoked, new pair is issued.
     */
    @Transactional
    public AuthResponse refresh(RefreshTokenRequest request) {
        String rawToken = request.refreshToken();
        if (rawToken == null || rawToken.isBlank()) {
            throw new BusinessException(ErrorCode.AUTH_TOKEN_INVALID);
        }

        String tokenHash = TokenHashUtil.sha256Hex(rawToken);
        String userIdStr = redisTemplate.opsForValue().get("refresh_token:" + tokenHash);

        if (userIdStr == null) {
            throw new BusinessException(ErrorCode.AUTH_REFRESH_TOKEN_REVOKED);
        }

        // Revoke old token
        redisTemplate.delete("refresh_token:" + tokenHash);
        redisTemplate.opsForSet().remove("user_refresh_tokens:" + userIdStr, tokenHash);

        User user = userRepository
                .findById(UUID.fromString(userIdStr))
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

        log.info("Token refreshed for user: {}", user.getId());
        return tokenIssuer.issue(user);
    }

    /**
     * Logout by revoking all refresh tokens for the user.
     */
    public void logout(UUID userId) {
        tokenIssuer.revokeAll(userId);
        log.info("Logged out user: {}", userId);
    }

    /**
     * Get the current authenticated user's profile.
     */
    @Transactional(readOnly = true)
    public AuthResponse.UserProfile getMe(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        return tokenIssuer.toUserProfile(user);
    }
}
