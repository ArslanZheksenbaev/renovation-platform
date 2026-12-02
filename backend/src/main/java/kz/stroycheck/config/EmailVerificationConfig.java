package kz.stroycheck.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Email verification configuration properties.
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "email-verification")
public class EmailVerificationConfig {

    /** Whether email verification is enabled. Disable for testing. */
    private boolean enabled = true;

    /** Token validity duration in hours. */
    private int tokenTtlHours = 24;

    /** Maximum resend requests per user per hour. */
    private int resendLimitPerHour = 3;

    /** Base URL for verification links (PWA frontend URL). */
    private String baseUrl = "http://localhost:3000";

    /** Path for the verification page on the frontend. */
    private String verifyPath = "/verify-email";
}
