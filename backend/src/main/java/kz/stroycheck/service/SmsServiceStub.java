package kz.stroycheck.service;

import jakarta.annotation.PostConstruct;
import java.util.Arrays;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/**
 * Stub SMS service for development and testing.
 * <p>
 * Logs the verification code to console instead of sending a real SMS.
 * Activated when sms.provider=stub (default for dev profile).
 * </p>
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "sms.provider", havingValue = "stub", matchIfMissing = true)
public class SmsServiceStub implements SmsService {

    private final Environment environment;

    public SmsServiceStub(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    public void warnIfProduction() {
        String[] activeProfiles = environment.getActiveProfiles();
        boolean isProduction = Arrays.stream(activeProfiles)
                .anyMatch(p -> p.equalsIgnoreCase("prod") || p.equalsIgnoreCase("production"));

        if (isProduction) {
            throw new IllegalStateException("SMS provider is set to 'stub' in PRODUCTION profile! "
                    + "Set SMS_PROVIDER=smsc and configure SMSC credentials.");
        }

        log.warn(" SmsServiceStub is active — SMS codes will be logged, not sent. "
                + "This is acceptable only for development/testing.");
    }

    @Override
    public void sendVerificationCode(String phone, String code) {
        log.info("╔══════════════════════════════════════════╗");
        log.info("║  [STUB SMS] Verification code            ║");
        log.info("║  Phone: {}                       ║", phone);
        log.info("║  Code:  {}                             ║", code);
        log.info("╚══════════════════════════════════════════╝");
    }
}
