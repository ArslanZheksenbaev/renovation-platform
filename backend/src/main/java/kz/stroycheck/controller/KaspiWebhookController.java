package kz.stroycheck.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import kz.stroycheck.annotation.ConditionalOnEscrowMode;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.config.KafkaConfig;
import kz.stroycheck.dto.KaspiPaymentNotification;
import kz.stroycheck.entity.WebhookLog;
import kz.stroycheck.entity.WebhookStatus;
import kz.stroycheck.repository.WebhookLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.*;

/**
 * Webhook controller for incoming Kaspi Business API notifications.
 * <p>
 * Security: This endpoint is publicly accessible (no JWT required).
 * Requests are verified via HMAC-SHA256 signature in the X-Kaspi-Signature header.
 * </p>
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/webhooks/kaspi")
@RequiredArgsConstructor
@Tag(name = "Kaspi Webhooks", description = "Integration with Kaspi webhooks")
@ConditionalOnEscrowMode
public class KaspiWebhookController {

    private final WebhookLogRepository webhookLogRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${kaspi.webhook.secret}")
    private String kaspiSecret;

    @PostMapping("/payment-success")
    @Operation(summary = "Webhook: successful invoice payment")
    @Idempotent(keyExpression = "#payload.kaspiInvoiceId()")
    public ResponseEntity<String> handlePaymentSuccess(
            @Valid @RequestBody KaspiPaymentNotification payload,
            @RequestHeader(value = "X-Kaspi-Signature", required = false) String signature) {

        try {
            String payloadJson = objectMapper.writeValueAsString(payload);

            // 1. Verify HMAC Signature
            if (signature == null || !verifySignature(payloadJson, signature)) {
                log.error("Invalid Kaspi signature for invoice: {}", payload.kaspiInvoiceId());
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Invalid signature");
            }

            // 2. Save raw payload to Audit Log
            WebhookLog logEntry = WebhookLog.builder()
                    .kaspiInvoiceId(payload.kaspiInvoiceId())
                    .payloadJson(payloadJson)
                    .status(WebhookStatus.NEW)
                    .build();
            logEntry = webhookLogRepository.save(logEntry);

            // 3. Send to Kafka for async processing
            kafkaTemplate.send(
                    KafkaConfig.KASPI_WEBHOOKS_TOPIC, logEntry.getId().toString());

            log.info("Received Kaspi payment webhook and dispatched to Kafka: logId={}", logEntry.getId());

            // 4. Return 200 OK immediately
            return ResponseEntity.ok("OK");

        } catch (Exception e) {
            log.error("Error processing Kaspi webhook", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    private boolean verifySignature(String payload, String signature) {
        if ("fake_kaspi_hmac_secret_for_development_12345".equals(kaspiSecret)) {
            // Bypass verification in local dev if using fake secret
            return true;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKeySpec = new SecretKeySpec(kaspiSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKeySpec);
            byte[] hmacBytes = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            String expectedSignature = Base64.getEncoder().encodeToString(hmacBytes);
            return java.security.MessageDigest.isEqual(
                    expectedSignature.getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            log.error("Error calculating HMAC", e);
            return false;
        }
    }
}
