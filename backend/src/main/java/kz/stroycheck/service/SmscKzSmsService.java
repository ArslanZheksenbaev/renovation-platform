package kz.stroycheck.service;

import kz.stroycheck.config.SmsConfig;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * SMSC.kz SMS service implementation.
 * <p>
 * Sends real SMS messages via SMSC.kz HTTP API.
 * Activated when sms.provider=smsc.
 * </p>
 *
 * @see <a href="https://smsc.kz/api/">SMSC.kz API Documentation</a>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "sms.provider", havingValue = "smsc")
public class SmscKzSmsService implements SmsService {

    private final SmsConfig smsConfig;
    private final RestTemplate restTemplate = new RestTemplate();

    @Override
    public void sendVerificationCode(String phone, String code) {
        String message = String.format("StroyCheck KZ: Ваш код подтверждения: %s. Не сообщайте его никому.", code);

        try {
            String url = buildUrl(phone, message);

            log.info("Sending SMS via SMSC.kz to phone: {}", maskPhone(phone));

            ResponseEntity<String> response = restTemplate.getForEntity(url, String.class);

            if (response.getStatusCode().is2xxSuccessful()) {
                String body = response.getBody();
                // SMSC.kz returns "OK" or error code
                if (body != null && !body.startsWith("ERROR")) {
                    log.info("SMS sent successfully to {}", maskPhone(phone));
                } else {
                    log.error("SMSC.kz returned error: {}", body);
                    throw new BusinessException(ErrorCode.SMS_SEND_FAILED, "SMS provider error: " + body);
                }
            } else {
                log.error("SMSC.kz HTTP error: {}", response.getStatusCode());
                throw new BusinessException(
                        ErrorCode.SMS_SEND_FAILED, "SMS provider HTTP error: " + response.getStatusCode());
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to send SMS via SMSC.kz: {}", e.getMessage(), e);
            throw new BusinessException(ErrorCode.SMS_SEND_FAILED, "Failed to send SMS: " + e.getMessage(), e);
        }
    }

    /**
     * Build the SMSC.kz API URL with query parameters.
     *
     * @param phone   recipient phone
     * @param message SMS text
     * @return full URL for the SMSC.kz send endpoint
     */
    private String buildUrl(String phone, String message) {
        SmsConfig.Smsc smsc = smsConfig.getSmsc();

        return UriComponentsBuilder.fromHttpUrl(smsc.getBaseUrl())
                .queryParam("login", smsc.getLogin())
                .queryParam("psw", smsc.getPassword())
                .queryParam("phones", normalizePhone(phone))
                .queryParam("mes", message)
                .queryParam("sender", smsc.getSender())
                .queryParam("fmt", 3) // JSON response format
                .queryParam("charset", "utf-8")
                .build()
                .toUriString();
    }

    /**
     * Normalize phone number to format expected by SMSC.kz (without + prefix).
     */
    private String normalizePhone(String phone) {
        if (phone == null) return "";
        String normalized = phone.replaceAll("[^\\d]", "");
        if (normalized.startsWith("8") && normalized.length() == 11) {
            normalized = "7" + normalized.substring(1);
        }
        return normalized;
    }

    /**
     * Mask phone number for logging (show only last 4 digits).
     */
    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 4) return "****";
        return "***" + phone.substring(phone.length() - 4);
    }
}
