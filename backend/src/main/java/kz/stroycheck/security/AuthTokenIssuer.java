package kz.stroycheck.security;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import kz.stroycheck.config.JwtConfig;
import kz.stroycheck.dto.AuthResponse;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.IdentityProvider;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.UserIdentityRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Issues and revokes token pairs: access JWT plus a refresh token kept as a SHA-256 hash in Redis.
 * Shared by password login and sign-in through Google.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthTokenIssuer {

    private final StringRedisTemplate redisTemplate;
    private final JwtService jwtService;
    private final JwtConfig jwtConfig;
    private final BrigadeRepository brigadeRepository;
    private final UserIdentityRepository userIdentityRepository;

    /** Issue a new access/refresh pair for the user. */
    public AuthResponse issue(User user) {
        String accessToken = jwtService.generateAccessToken(
                user.getId(), user.getEmail(), user.getRole().name());

        String rawRefreshToken = jwtService.generateRefreshTokenValue();
        String hashedToken = TokenHashUtil.sha256Hex(rawRefreshToken);

        Duration expiry = Duration.ofSeconds(jwtConfig.getRefreshTokenExpiry());
        redisTemplate
                .opsForValue()
                .set("refresh_token:" + hashedToken, user.getId().toString(), expiry);

        String setKey = "user_refresh_tokens:" + user.getId();
        redisTemplate.opsForSet().add(setKey, hashedToken);
        redisTemplate.expire(setKey, expiry);

        return new AuthResponse(accessToken, rawRefreshToken, toUserProfile(user));
    }

    public AuthResponse.UserProfile toUserProfile(User user) {
        Boolean isVerified = false;
        if (user.getRole() == UserRole.BRIGADE) {
            isVerified = brigadeRepository
                    .findByUserId(user.getId())
                    .map(BrigadeProfile::getIsVerified)
                    .orElse(false);
        }
        boolean googleLinked = user.getId() != null
                && userIdentityRepository.existsByUserIdAndProvider(user.getId(), IdentityProvider.GOOGLE);

        return new AuthResponse.UserProfile(
                user.getId(),
                user.getEmail(),
                user.getPhone(),
                user.getFullName(),
                user.getRole(),
                user.getCity(),
                user.getAvatarUrl(),
                user.getIsEmailVerified(),
                isVerified,
                user.getCreatedAt(),
                user.getPasswordHash() != null,
                googleLinked,
                user.getPhoneVerifiedAt() != null);
    }

    /** Revoke every refresh token of the user. */
    public void revokeAll(UUID userId) {
        String setKey = "user_refresh_tokens:" + userId;
        Set<String> tokenHashes = redisTemplate.opsForSet().members(setKey);
        if (tokenHashes != null && !tokenHashes.isEmpty()) {
            for (String hash : tokenHashes) {
                redisTemplate.delete("refresh_token:" + hash);
            }
        }
        redisTemplate.delete(setKey);
        log.info("Revoked refresh tokens of user: {}", userId);
    }
}
