package kz.stroycheck.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * SMS service configuration properties.
 * Supports SMSC.kz and stub (dev) providers.
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "sms")
public class SmsConfig {

    /** Active provider: "stub" for development, "smsc" for production (SMSC.kz). */
    private String provider = "stub";

    /** Length of the generated verification code. */
    private int codeLength = 6;

    /** Time-to-live for SMS codes in seconds. */
    private int codeTtlSeconds = 300;

    /** Maximum verification attempts per code. */
    private int maxAttempts = 3;

    /** Maximum SMS requests per user in a 10-minute window. */
    private int rateLimitPer10min = 3;

    /** SMSC.kz provider configuration. */
    private Smsc smsc = new Smsc();

    @Getter
    @Setter
    public static class Smsc {
        /** SMSC.kz login. */
        private String login;
        /** SMSC.kz password or API key. */
        private String password;
        /** SMSC.kz API base URL. */
        private String baseUrl = "https://smsc.kz/sys/send.php";
        /** Sender name (must be registered in SMSC.kz). */
        private String sender = "StroyCheck";
    }
}
