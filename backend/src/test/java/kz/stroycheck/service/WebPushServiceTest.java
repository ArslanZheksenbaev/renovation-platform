package kz.stroycheck.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import kz.stroycheck.entity.PushSubscription;
import kz.stroycheck.repository.PushSubscriptionRepository;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.apache.http.HttpResponse;
import org.apache.http.StatusLine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class WebPushServiceTest {

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private PushSubscriptionRepository pushSubscriptionRepository;

    @Mock
    private PushService pushService;

    @InjectMocks
    private WebPushService webPushService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(webPushService, "pushService", pushService);
        ReflectionTestUtils.setField(webPushService, "frontendUrl", "http://localhost:3000");
    }

    @Test
    void sendPush_Success() throws Exception {
        // Arrange
        PushSubscription sub = PushSubscription.builder()
                .endpoint("http://endpoint")
                .p256dh("BK0-NaezpH3X8CHdqHgbl_aVwjSnIVQnJqWQBp5GgHtW0Qsc0IOxMOz3BMMCN8BG4_Eq8YyupGpaafDZd4OlyDI")
                .auth("a7_xWgDB-ICvG0R3-OUZEA")
                .build();

        when(objectMapper.writeValueAsString(any())).thenReturn("{}");
        HttpResponse response = mock(HttpResponse.class);
        StatusLine statusLine = mock(StatusLine.class);
        when(statusLine.getStatusCode()).thenReturn(201);
        when(response.getStatusLine()).thenReturn(statusLine);
        when(pushService.send(any(Notification.class))).thenReturn(response);

        // Act
        webPushService.sendPush(sub, "Title", "Body", "/link");

        // Assert
        verify(pushService).send(any(Notification.class));
        verify(pushSubscriptionRepository, never()).delete(any());
    }

    @Test
    void sendPush_DeletesSubscription_WhenGone410() throws Exception {
        // Arrange
        PushSubscription sub = PushSubscription.builder()
                .endpoint("http://endpoint")
                .p256dh("BK0-NaezpH3X8CHdqHgbl_aVwjSnIVQnJqWQBp5GgHtW0Qsc0IOxMOz3BMMCN8BG4_Eq8YyupGpaafDZd4OlyDI")
                .auth("a7_xWgDB-ICvG0R3-OUZEA")
                .build();

        when(objectMapper.writeValueAsString(any())).thenReturn("{}");
        HttpResponse response = mock(HttpResponse.class);
        StatusLine statusLine = mock(StatusLine.class);
        when(statusLine.getStatusCode()).thenReturn(410);
        when(response.getStatusLine()).thenReturn(statusLine);
        when(pushService.send(any(Notification.class))).thenReturn(response);

        // Act
        webPushService.sendPush(sub, "Title", "Body", "/link");

        // Assert
        verify(pushSubscriptionRepository).delete(sub);
    }

    @Test
    void sendPush_DoesNothing_WhenPushServiceIsNull() throws Exception {
        // Arrange
        ReflectionTestUtils.setField(webPushService, "pushService", null);
        PushSubscription sub = PushSubscription.builder().build();

        // Act
        webPushService.sendPush(sub, "Title", "Body", "/link");

        // Assert
        verify(pushService, never()).send(any());
    }
}
