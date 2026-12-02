package kz.stroycheck.kafka;

import kz.stroycheck.config.KafkaConfig;
import kz.stroycheck.kafka.event.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Listens for domain events AFTER the transaction commits
 * and dispatches them to Kafka topics.
 *
 * This guarantees that the consumer will always find the entity
 * in the database, because the commit has already happened.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaEventPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper =
            new com.fasterxml.jackson.databind.ObjectMapper();

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onContractGeneration(ContractGenerationEvent event) {
        log.info("Publishing contract generation event: contractId={}", event.contractId());
        kafkaTemplate.send(
                KafkaConfig.CONTRACT_GENERATION_TOPIC, event.contractId().toString());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onContractPdf(ContractPdfEvent event) {
        log.info("Publishing contract PDF event: contractId={}", event.contractId());
        kafkaTemplate.send(KafkaConfig.CONTRACT_PDF_TOPIC, event.contractId().toString());
    }

    /** Keyed by milestone: deliveries for one milestone land in one partition and are processed in order. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMilestoneAct(MilestoneActEvent event) {
        log.info("Publishing milestone act event: milestoneId={}", event.milestoneId());
        kafkaTemplate.send(
                KafkaConfig.MILESTONE_ACT_TOPIC,
                event.milestoneId().toString(),
                event.milestoneId().toString());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onKaspiInvoice(KaspiInvoiceEvent event) {
        log.info("Publishing Kaspi invoice event: invoiceId={}", event.invoiceId());
        kafkaTemplate.send(KafkaConfig.KASPI_INVOICE_TOPIC, event.invoiceId().toString());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPaymentEvent(PaymentEvent event) {
        log.info("Publishing payment event: type={}, paymentId={}", event.type(), event.paymentId());
        try {
            String payload = objectMapper.writeValueAsString(event);
            kafkaTemplate.send(
                    KafkaConfig.PAYMENT_EVENTS_TOPIC, event.paymentId().toString(), payload);
        } catch (Exception e) {
            log.error("Failed to publish payment event", e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPushNotification(PushNotificationEvent event) {
        log.info("Publishing push notification event to Kafka: userId={}", event.userId());
        try {
            String payload = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(event);
            kafkaTemplate.send(
                    KafkaConfig.PUSH_NOTIFICATIONS_TOPIC, event.userId().toString(), payload);
        } catch (Exception e) {
            log.error("Failed to serialize push notification event", e);
        }
    }
}
