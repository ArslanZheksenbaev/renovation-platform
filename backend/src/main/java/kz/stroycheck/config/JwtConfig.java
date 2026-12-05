package kz.stroycheck.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * JWT configuration properties bound from application.yml.
 */
@Slf4j
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "jwt")
public class JwtConfig {

    private String secret;

    private long accessTokenExpiry = 900;

    private long refreshTokenExpiry = 2592000;

    private static final String KNOWN_DEV_SECRET =
            "bXlfc3VwZXJfc2VjcmV0X2tleV9mb3JfZGV2ZWxvcG1lbnRfb25seV9jaGFuZ2VfaW5fcHJvZHVjdGlvbg==";

    @PostConstruct
    public void validateSecret() {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "JWT_SECRET environment variable is not set. Application cannot start without a JWT secret.");
        }
        if (KNOWN_DEV_SECRET.equals(secret)) {
            log.warn(" JWT secret is set to the known development placeholder! "
                    + "Change JWT_SECRET before deploying to production.");
        }
        if (secret.length() < 32) {
            throw new IllegalStateException(
                    "JWT secret is too short (minimum 32 characters). Please set a strong JWT_SECRET.");
        }
    }
}
