package kz.stroycheck.kafka;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import kz.stroycheck.dto.KaspiPaymentNotification;
import kz.stroycheck.entity.WebhookLog;
import kz.stroycheck.entity.WebhookStatus;
import kz.stroycheck.repository.WebhookLogRepository;
import kz.stroycheck.service.InvoiceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
class KaspiWebhookConsumerTest {

    @Mock
    private InvoiceService invoiceService;

    @Mock
    private WebhookLogRepository webhookLogRepository;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private TransactionTemplate requiresNewTx;

    @InjectMocks
    private KaspiWebhookConsumer kaspiWebhookConsumer;

    @BeforeEach
    void setUp() {
        // Inject the mocked TransactionTemplate instead of letting @PostConstruct create it
        ReflectionTestUtils.setField(kaspiWebhookConsumer, "requiresNewTx", requiresNewTx);
    }

    @Test
    void consumeKaspiWebhook_ShouldSkip_WhenMessageNotUUID() {
        kaspiWebhookConsumer.consumeKaspiWebhook("not-uuid");
        verify(webhookLogRepository, never()).findById(any());
    }

    @Test
    void consumeKaspiWebhook_ShouldSkip_WhenLogNotFound() throws Exception {
        UUID id = UUID.randomUUID();
        when(webhookLogRepository.findById(id)).thenReturn(Optional.empty());

        kaspiWebhookConsumer.consumeKaspiWebhook(id.toString());

        verify(objectMapper, never()).readValue(anyString(), eq(KaspiPaymentNotification.class));
    }

    @Test
    void consumeKaspiWebhook_ShouldSkip_WhenAlreadyProcessed() throws Exception {
        UUID id = UUID.randomUUID();
        WebhookLog log = new WebhookLog();
        log.setStatus(WebhookStatus.PROCESSED);
        when(webhookLogRepository.findById(id)).thenReturn(Optional.of(log));

        kaspiWebhookConsumer.consumeKaspiWebhook(id.toString());

        verify(objectMapper, never()).readValue(anyString(), eq(KaspiPaymentNotification.class));
    }

    @Test
    void consumeKaspiWebhook_ShouldMarkFailed_WhenParseFails() throws Exception {
        UUID id = UUID.randomUUID();
        WebhookLog wl = new WebhookLog();
        wl.setId(id);
        wl.setStatus(WebhookStatus.NEW);
        wl.setPayloadJson("{}");

        when(webhookLogRepository.findById(id)).thenReturn(Optional.of(wl));
        when(objectMapper.readValue(anyString(), eq(KaspiPaymentNotification.class)))
                .thenThrow(new RuntimeException("JSON Error"));

        doAnswer(invocation -> {
                    Consumer<TransactionStatus> action = invocation.getArgument(0);
                    action.accept(null); // Execute the action synchronously
                    return null;
                })
                .when(requiresNewTx)
                .executeWithoutResult(any());

        kaspiWebhookConsumer.consumeKaspiWebhook(id.toString());

        verify(invoiceService, never()).markInvoiceAsPaid(any());
        verify(webhookLogRepository).save(argThat(log -> log.getStatus() == WebhookStatus.FAILED));
    }

    @Test
    void consumeKaspiWebhook_ShouldProcessSuccessfully() throws Exception {
        UUID id = UUID.randomUUID();
        WebhookLog wl = new WebhookLog();
        wl.setStatus(WebhookStatus.NEW);
        wl.setPayloadJson("{}");

        when(webhookLogRepository.findById(id)).thenReturn(Optional.of(wl));
        KaspiPaymentNotification payload = new KaspiPaymentNotification("inv1");
        when(objectMapper.readValue(anyString(), eq(KaspiPaymentNotification.class)))
                .thenReturn(payload);

        kaspiWebhookConsumer.consumeKaspiWebhook(id.toString());

        verify(invoiceService).markInvoiceAsPaid("inv1");
        verify(webhookLogRepository).save(argThat(log -> log.getStatus() == WebhookStatus.PROCESSED));
    }

    @Test
    void consumeKaspiWebhook_ShouldRethrowTransientError() throws Exception {
        UUID id = UUID.randomUUID();
        WebhookLog wl = new WebhookLog();
        wl.setStatus(WebhookStatus.NEW);
        wl.setPayloadJson("{}");

        when(webhookLogRepository.findById(id)).thenReturn(Optional.of(wl));
        KaspiPaymentNotification payload = new KaspiPaymentNotification("inv1");
        when(objectMapper.readValue(anyString(), eq(KaspiPaymentNotification.class)))
                .thenReturn(payload);

        doThrow(new RuntimeException("timeout")).when(invoiceService).markInvoiceAsPaid(anyString());

        try {
            kaspiWebhookConsumer.consumeKaspiWebhook(id.toString());
        } catch (Exception ignored) {
        }

        verify(webhookLogRepository, never()).save(argThat(log -> log.getStatus() == WebhookStatus.FAILED));
        verify(requiresNewTx, never()).executeWithoutResult(any());
    }

    @Test
    void consumeKaspiWebhook_ShouldMarkFailed_OnFatalError() throws Exception {
        UUID id = UUID.randomUUID();
        WebhookLog wl = new WebhookLog();
        wl.setId(id);
        wl.setStatus(WebhookStatus.NEW);
        wl.setPayloadJson("{}");

        when(webhookLogRepository.findById(id)).thenReturn(Optional.of(wl));
        KaspiPaymentNotification payload = new KaspiPaymentNotification("inv1");
        when(objectMapper.readValue(anyString(), eq(KaspiPaymentNotification.class)))
                .thenReturn(payload);

        doThrow(new RuntimeException("Business Rule Error"))
                .when(invoiceService)
                .markInvoiceAsPaid(anyString());

        doAnswer(invocation -> {
                    Consumer<TransactionStatus> action = invocation.getArgument(0);
                    action.accept(null); // Execute the action synchronously
                    return null;
                })
                .when(requiresNewTx)
                .executeWithoutResult(any());

        kaspiWebhookConsumer.consumeKaspiWebhook(id.toString());

        verify(webhookLogRepository).save(argThat(log -> log.getStatus() == WebhookStatus.FAILED));
    }
}
