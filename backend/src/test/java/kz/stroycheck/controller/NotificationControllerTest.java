package kz.stroycheck.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.dto.NotificationDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.PushSubscriptionRequest;
import kz.stroycheck.entity.Notification;
import kz.stroycheck.mapper.NotificationMapper;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
class NotificationControllerTest {

    @Mock
    private NotificationService notificationService;

    @Mock
    private NotificationMapper notificationMapper;

    @Mock
    private SecurityUtils securityUtils;

    @InjectMocks
    private NotificationController notificationController;

    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        // Assume all calls use this user ID
        lenient().when(securityUtils.getCurrentUserId()).thenReturn(userId);
    }

    @Test
    void getNotifications_ReturnsPage() {
        // Arrange
        Notification notification = Notification.builder().build();
        NotificationDto dto = new NotificationDto(
                UUID.randomUUID(),
                kz.stroycheck.entity.NotificationState.SYSTEM,
                "Title",
                "Body",
                "/link",
                false,
                null);
        Page<Notification> page = new PageImpl<>(List.of(notification));

        when(notificationService.getNotifications(userId, 0, 20)).thenReturn(page);
        when(notificationMapper.toDto(notification)).thenReturn(dto);

        // Act
        ResponseEntity<PageResponse<NotificationDto>> response = notificationController.getNotifications(0, 20);

        // Assert
        assertNotNull(response.getBody());
        assertEquals(1, response.getBody().items().size());
        assertEquals("Title", response.getBody().items().get(0).title());
    }

    @Test
    void getUnreadCount_ReturnsMap() {
        // Arrange
        when(notificationService.getUnreadCount(userId)).thenReturn(3L);

        // Act
        ResponseEntity<Map<String, Long>> response = notificationController.getUnreadCount();

        // Assert
        assertNotNull(response.getBody());
        assertEquals(3L, response.getBody().get("unreadCount"));
    }

    @Test
    void markRead_CallsService() {
        // Arrange
        UUID notificationId = UUID.randomUUID();

        // Act
        ResponseEntity<Void> response = notificationController.markRead(notificationId);

        // Assert
        verify(notificationService).markRead(notificationId, userId);
        assertEquals(200, response.getStatusCode().value());
    }

    @Test
    void markAllRead_CallsService() {
        // Act
        ResponseEntity<Void> response = notificationController.markAllRead();

        // Assert
        verify(notificationService).markAllRead(userId);
        assertEquals(200, response.getStatusCode().value());
    }

    @Test
    void subscribePush_CallsService() {
        // Arrange
        PushSubscriptionRequest req = new PushSubscriptionRequest("endpoint", "p256", "auth");

        // Act
        ResponseEntity<Void> response = notificationController.subscribePush(req);

        // Assert
        verify(notificationService).subscribePush(userId, "endpoint", "p256", "auth");
        assertEquals(200, response.getStatusCode().value());
    }

    @Test
    void unsubscribePush_CallsService() {
        // Act
        ResponseEntity<Void> response = notificationController.unsubscribePush("endpoint");

        // Assert
        verify(notificationService).unsubscribePush("endpoint", userId);
        assertEquals(200, response.getStatusCode().value());
    }
}
