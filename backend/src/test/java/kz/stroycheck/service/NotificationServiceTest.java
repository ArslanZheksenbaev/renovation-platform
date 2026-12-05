package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.Notification;
import kz.stroycheck.entity.NotificationState;
import kz.stroycheck.entity.PushSubscription;
import kz.stroycheck.entity.User;
import kz.stroycheck.kafka.event.PushNotificationEvent;
import kz.stroycheck.repository.NotificationRepository;
import kz.stroycheck.repository.PushSubscriptionRepository;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private PushSubscriptionRepository pushSubscriptionRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @InjectMocks
    private NotificationService notificationService;

    private User testUser;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        testUser = User.builder().build();
        testUser.setId(userId);
    }

    @Test
    void send_Success() {
        // Arrange
        when(userRepository.getReferenceById(userId)).thenReturn(testUser);

        // Act
        notificationService.send(userId, NotificationState.SYSTEM, "Title", "Body", "/link");

        // Assert
        ArgumentCaptor<Notification> notificationCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(notificationCaptor.capture());
        Notification savedNotification = notificationCaptor.getValue();
        assertEquals(testUser, savedNotification.getUser());
        assertEquals(NotificationState.SYSTEM, savedNotification.getType());
        assertEquals("Title", savedNotification.getTitle());
        assertEquals("Body", savedNotification.getBody());
        assertEquals("/link", savedNotification.getLink());
        assertFalse(savedNotification.isRead());

        ArgumentCaptor<PushNotificationEvent> eventCaptor = ArgumentCaptor.forClass(PushNotificationEvent.class);
        verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
        PushNotificationEvent publishedEvent = eventCaptor.getValue();
        assertEquals(userId, publishedEvent.userId());
        assertEquals("Title", publishedEvent.title());
        assertEquals("Body", publishedEvent.body());
        assertEquals("/link", publishedEvent.link());
    }

    @Test
    void getNotifications_ReturnsPage() {
        // Arrange
        PageRequest pageRequest = PageRequest.of(0, 10);
        Notification notification = Notification.builder().title("Test").build();
        Page<Notification> page = new PageImpl<>(List.of(notification));
        when(notificationRepository.findByUserIdOrderByCreatedAtDesc(userId, pageRequest))
                .thenReturn(page);

        // Act
        Page<Notification> result = notificationService.getNotifications(userId, 0, 10);

        // Assert
        assertEquals(1, result.getTotalElements());
        assertEquals("Test", result.getContent().get(0).getTitle());
    }

    @Test
    void getUnreadCount_ReturnsCount() {
        // Arrange
        when(notificationRepository.countByUserIdAndIsReadFalse(userId)).thenReturn(5L);

        // Act
        long count = notificationService.getUnreadCount(userId);

        // Assert
        assertEquals(5L, count);
    }

    @Test
    void markRead_Success() {
        // Arrange
        UUID notificationId = UUID.randomUUID();
        Notification notification =
                Notification.builder().user(testUser).isRead(false).build();
        when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));

        // Act
        notificationService.markRead(notificationId, userId);

        // Assert
        assertTrue(notification.isRead());
        verify(notificationRepository).save(notification);
    }

    @Test
    void markRead_IgnoresIfUserDiffers() {
        // Arrange
        UUID notificationId = UUID.randomUUID();
        User anotherUser = User.builder().build();
        anotherUser.setId(UUID.randomUUID());
        Notification notification =
                Notification.builder().user(anotherUser).isRead(false).build();
        when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));

        // Act
        notificationService.markRead(notificationId, userId);

        // Assert
        assertFalse(notification.isRead());
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void markAllRead_CallsRepository() {
        // Act
        notificationService.markAllRead(userId);

        // Assert
        verify(notificationRepository).markAllReadByUserId(userId);
    }

    @Test
    void subscribePush_Success() {
        // Arrange
        when(userRepository.findById(userId)).thenReturn(Optional.of(testUser));

        // Act
        notificationService.subscribePush(userId, "http://endpoint", "p256", "auth123");

        // Assert
        verify(pushSubscriptionRepository).deleteByEndpoint("http://endpoint");

        ArgumentCaptor<PushSubscription> captor = ArgumentCaptor.forClass(PushSubscription.class);
        verify(pushSubscriptionRepository).save(captor.capture());
        PushSubscription sub = captor.getValue();
        assertEquals(testUser, sub.getUser());
        assertEquals("http://endpoint", sub.getEndpoint());
        assertEquals("p256", sub.getP256dh());
        assertEquals("auth123", sub.getAuth());
    }

    @Test
    void unsubscribePush_Success() {
        // Arrange
        PushSubscription sub = PushSubscription.builder()
                .user(testUser)
                .endpoint("http://endpoint")
                .build();
        when(pushSubscriptionRepository.findByEndpoint("http://endpoint")).thenReturn(Optional.of(sub));

        // Act
        notificationService.unsubscribePush("http://endpoint", userId);

        // Assert
        verify(pushSubscriptionRepository).delete(sub);
    }

    @Test
    void unsubscribePush_IgnoresIfUserDiffers() {
        // Arrange
        User anotherUser = User.builder().build();
        anotherUser.setId(UUID.randomUUID());
        PushSubscription sub = PushSubscription.builder()
                .user(anotherUser)
                .endpoint("http://endpoint")
                .build();
        when(pushSubscriptionRepository.findByEndpoint("http://endpoint")).thenReturn(Optional.of(sub));

        // Act
        notificationService.unsubscribePush("http://endpoint", userId);

        // Assert
        verify(pushSubscriptionRepository, never()).delete(any());
    }
}
