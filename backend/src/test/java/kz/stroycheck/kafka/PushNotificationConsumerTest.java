package kz.stroycheck.kafka;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.PushSubscription;
import kz.stroycheck.kafka.event.PushNotificationEvent;
import kz.stroycheck.repository.PushSubscriptionRepository;
import kz.stroycheck.service.WebPushService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PushNotificationConsumerTest {

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private PushSubscriptionRepository pushSubscriptionRepository;

    @Mock
    private WebPushService webPushService;

    @InjectMocks
    private PushNotificationConsumer pushNotificationConsumer;

    private final UUID userId = UUID.randomUUID();
    private PushNotificationEvent event;
    private String jsonPayload = "{\"userId\":\"" + userId + "\"}";

    @BeforeEach
    void setUp() {
        event = new PushNotificationEvent(userId, "Title", "Body", "/link");
    }

    @Test
    void consume_Success() throws Exception {
        // Arrange
        when(objectMapper.readValue(jsonPayload, PushNotificationEvent.class)).thenReturn(event);
        PushSubscription sub1 = PushSubscription.builder().endpoint("e1").build();
        PushSubscription sub2 = PushSubscription.builder().endpoint("e2").build();
        when(pushSubscriptionRepository.findByUserId(userId)).thenReturn(List.of(sub1, sub2));

        // Act
        pushNotificationConsumer.consume(jsonPayload);

        // Assert
        verify(webPushService).sendPush(sub1, "Title", "Body", "/link");
        verify(webPushService).sendPush(sub2, "Title", "Body", "/link");
    }

    @Test
    void consume_NoSubscriptions_DoesNotCallWebPush() throws Exception {
        // Arrange
        when(objectMapper.readValue(jsonPayload, PushNotificationEvent.class)).thenReturn(event);
        when(pushSubscriptionRepository.findByUserId(userId)).thenReturn(Collections.emptyList());

        // Act
        pushNotificationConsumer.consume(jsonPayload);

        // Assert
        verify(webPushService, never()).sendPush(any(), any(), any(), any());
    }

    @Test
    void consume_ThrowsRuntimeException_WhenDeserializationFails() throws Exception {
        // Arrange
        when(objectMapper.readValue(jsonPayload, PushNotificationEvent.class))
                .thenThrow(new RuntimeException("JSON error"));

        // Act & Assert
        assertThrows(RuntimeException.class, () -> pushNotificationConsumer.consume(jsonPayload));
        verify(pushSubscriptionRepository, never()).findByUserId(any());
        verify(webPushService, never()).sendPush(any(), any(), any(), any());
    }
}
