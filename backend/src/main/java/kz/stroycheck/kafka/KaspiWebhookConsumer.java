package kz.stroycheck.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.annotation.ConditionalOnEscrowMode;
import kz.stroycheck.config.KafkaConfig;
import kz.stroycheck.dto.KaspiPaymentNotification;
import kz.stroycheck.entity.WebhookLog;
import kz.stroycheck.entity.WebhookStatus;
import kz.stroycheck.repository.WebhookLogRepository;
import kz.stroycheck.service.InvoiceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnEscrowMode
public class KaspiWebhookConsumer {

    private final InvoiceService invoiceService;
    private final WebhookLogRepository webhookLogRepository;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;

    private TransactionTemplate requiresNewTx;

    @PostConstruct
    void init() {
        requiresNewTx = new TransactionTemplate(transactionManager);
        requiresNewTx.setPropagationBehavior(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    @KafkaListener(topics = KafkaConfig.KASPI_WEBHOOKS_TOPIC, groupId = "stroycheck-group")
    public void consumeKaspiWebhook(String message) {
        log.info("Received Kafka message from kaspi-webhooks topic");

        UUID logId;
        try {
            logId = UUID.fromString(message);
        } catch (Exception e) {
            log.error("Failed to parse WebhookLog ID from Kafka message: {}", message, e);
            return;
        }

        WebhookLog webhookLog = webhookLogRepository.findById(logId).orElse(null);
        if (webhookLog == null) {
            log.error("WebhookLog not found for id: {}", logId);
            return;
        }

        if (webhookLog.getStatus() == WebhookStatus.PROCESSED) {
            log.info("WebhookLog id={} is already PROCESSED. Skipping duplicate delivery.", logId);
            return;
        }

        KaspiPaymentNotification payload;
        try {
            payload = objectMapper.readValue(webhookLog.getPayloadJson(), KaspiPaymentNotification.class);
        } catch (Exception e) {
            log.error("Fatal error: Failed to parse Kaspi webhook JSON for log id={}", logId, e);
            markWebhookFailed(logId);
            return;
        }

        try {
            log.info("Processing Kaspi payment for invoice: {}", payload.kaspiInvoiceId());
            invoiceService.markInvoiceAsPaid(payload.kaspiInvoiceId());

            webhookLog.setStatus(WebhookStatus.PROCESSED);
            webhookLog.setProcessedAt(OffsetDateTime.now());
            webhookLogRepository.save(webhookLog);

        } catch (Exception e) {
            if (isTransientError(e)) {
                log.warn("Transient error processing Kaspi webhook log id={}. Rethrowing for Kafka retry.", logId, e);
                throw e;
            } else {
                log.error("Fatal error processing Kaspi webhook log id={}: {}", logId, e.getMessage(), e);
                markWebhookFailed(logId);
            }
        }
    }

    /**
     * Marks webhook as FAILED in a separate REQUIRES_NEW transaction.
     * This ensures the status is persisted even if the outer transaction rolls back.
     */
    private void markWebhookFailed(UUID logId) {
        requiresNewTx.executeWithoutResult(
                status -> webhookLogRepository.findById(logId).ifPresent(wl -> {
                    wl.setStatus(WebhookStatus.FAILED);
                    webhookLogRepository.save(wl);
                }));
    }

    private boolean isTransientError(Exception e) {
        if (e instanceof java.net.SocketTimeoutException || e instanceof java.net.ConnectException) {
            return true;
        }
        String msg = e.getMessage() != null ? e.getMessage().toLowerCase() : "";
        return msg.contains("timeout")
                || msg.contains("connection")
                || msg.contains("502")
                || msg.contains("503")
                || msg.contains("504");
    }
}
