package kz.stroycheck.kafka;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import java.util.UUID;
import kz.stroycheck.kafka.event.ContractGenerationEvent;
import kz.stroycheck.kafka.event.ContractPdfEvent;
import kz.stroycheck.kafka.event.KaspiInvoiceEvent;
import kz.stroycheck.kafka.event.PushNotificationEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

@ExtendWith(MockitoExtension.class)
class KafkaEventPublisherTest {

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @InjectMocks
    private KafkaEventPublisher publisher;

    @Test
    void onContractGeneration_ShouldSendToKafka() {
        UUID contractId = UUID.randomUUID();
        publisher.onContractGeneration(new ContractGenerationEvent(contractId));
        verify(kafkaTemplate).send(eq("contract-generation"), eq(contractId.toString()));
    }

    @Test
    void onContractPdf_ShouldSendToKafka() {
        UUID contractId = UUID.randomUUID();
        publisher.onContractPdf(new ContractPdfEvent(contractId));
        verify(kafkaTemplate).send(eq("contract-pdf-generation"), eq(contractId.toString()));
    }

    @Test
    void onKaspiInvoice_ShouldSendToKafka() {
        UUID invoiceId = UUID.randomUUID();
        publisher.onKaspiInvoice(new KaspiInvoiceEvent(invoiceId));
        verify(kafkaTemplate).send(eq("kaspi-invoice-creation"), eq(invoiceId.toString()));
    }

    @Test
    void onPushNotification_ShouldSendToKafka() {
        UUID userId = UUID.randomUUID();
        publisher.onPushNotification(new PushNotificationEvent(userId, "Title", "Body", "/link"));
        verify(kafkaTemplate).send(eq("push-notifications"), eq(userId.toString()), anyString());
    }
}
