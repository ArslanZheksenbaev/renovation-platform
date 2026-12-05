package kz.stroycheck.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import kz.stroycheck.dto.KaspiPaymentNotification;
import kz.stroycheck.entity.WebhookLog;
import kz.stroycheck.repository.WebhookLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = KaspiWebhookController.class)
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
@org.springframework.test.context.TestPropertySource(properties = "stroycheck.payments.mode=ESCROW")
class KaspiWebhookControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private WebhookLogRepository webhookLogRepository;

    @MockBean
    private KafkaTemplate<String, String> kafkaTemplate;

    // Assuming there are Security filters that need to be bypassed, usually WebMvcTest needs some config.
    // Or we disable security via mock beans. We'll rely on the actual @WebMvcTest behavior.
    // We can also @MockBean JwtService if JwtAuthFilter complains.
    @MockBean
    private kz.stroycheck.security.JwtService jwtService;

    @MockBean
    private kz.stroycheck.security.JwtAuthFilter jwtAuthFilter;

    @Autowired
    private KaspiWebhookController controller;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "kaspiSecret", "fake_kaspi_hmac_secret_for_development_12345");
    }

    @Test
    void handlePaymentSuccess_ShouldReturnOk_WhenSignatureIsValid() throws Exception {
        KaspiPaymentNotification payload = new KaspiPaymentNotification("inv123");
        String payloadJson = objectMapper.writeValueAsString(payload);

        WebhookLog savedLog = WebhookLog.builder()
                .id(java.util.UUID.randomUUID())
                .kaspiInvoiceId("inv123")
                .build();
        when(webhookLogRepository.save(any(WebhookLog.class))).thenReturn(savedLog);

        mockMvc.perform(post("/api/v1/webhooks/kaspi/payment-success")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadJson)
                        .header("X-Kaspi-Signature", "any_signature_because_fake_secret"))
                .andExpect(status().isOk())
                .andExpect(content().string("OK"));

        verify(webhookLogRepository).save(any(WebhookLog.class));
        verify(kafkaTemplate).send(eq("kaspi-webhooks"), eq(savedLog.getId().toString()));
    }

    @Test
    void handlePaymentSuccess_ShouldReturnForbidden_WhenSignatureIsInvalidAndRealSecret() throws Exception {
        ReflectionTestUtils.setField(controller, "kaspiSecret", "real_secret_not_fake");

        KaspiPaymentNotification payload = new KaspiPaymentNotification("inv123");
        String payloadJson = objectMapper.writeValueAsString(payload);

        mockMvc.perform(post("/api/v1/webhooks/kaspi/payment-success")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadJson)
                        .header("X-Kaspi-Signature", "wrong_signature"))
                .andExpect(status().isForbidden())
                .andExpect(content().string("Invalid signature"));

        verify(webhookLogRepository, never()).save(any());
        verify(kafkaTemplate, never()).send(anyString(), anyString());
    }
}
