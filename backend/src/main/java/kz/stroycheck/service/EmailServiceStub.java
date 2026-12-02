package kz.stroycheck.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Stub email service for development and testing.
 * <p>
 * Logs the email content to console instead of sending a real email.
 * Activated when spring.mail.host is not set or empty.
 * </p>
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "spring.mail.host", havingValue = "stub", matchIfMissing = true)
public class EmailServiceStub implements EmailService {

    @Override
    public void sendEmail(String to, String subject, String body) {
        log.info("╔══════════════════════════════════════════╗");
        log.info("║  [STUB EMAIL]                            ║");
        log.info("║  To:      {}                       ║", to);
        log.info("║  Subject: {}                       ║", subject);
        log.info("║  Body:    \n{}                             ║", body);
        log.info("╚══════════════════════════════════════════╝");
    }
}
