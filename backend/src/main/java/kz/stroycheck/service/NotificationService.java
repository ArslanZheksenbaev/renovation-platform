package kz.stroycheck.service;

import java.util.UUID;
import kz.stroycheck.entity.Notification;
import kz.stroycheck.entity.NotificationState;
import kz.stroycheck.entity.PushSubscription;
import kz.stroycheck.entity.User;
import kz.stroycheck.kafka.event.PushNotificationEvent;
import kz.stroycheck.repository.NotificationRepository;
import kz.stroycheck.repository.PushSubscriptionRepository;
import kz.stroycheck.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Transactional
    public void send(UUID userId, NotificationState type, String title, String body, String link) {
        User user = userRepository.getReferenceById(userId);

        Notification notification = Notification.builder()
                .user(user)
                .type(type)
                .title(title)
                .body(body)
                .link(link)
                .isRead(false)
                .build();
        notificationRepository.save(notification);

        applicationEventPublisher.publishEvent(new PushNotificationEvent(userId, title, body, link));
    }

    public Page<Notification> getNotifications(UUID userId, int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return notificationRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable);
    }

    public long getUnreadCount(UUID userId) {
        return notificationRepository.countByUserIdAndIsReadFalse(userId);
    }

    @Transactional
    public void markRead(UUID notificationId, UUID userId) {
        notificationRepository.findById(notificationId).ifPresent(notification -> {
            if (notification.getUser().getId().equals(userId)) {
                notification.setRead(true);
                notificationRepository.save(notification);
            }
        });
    }

    @Transactional
    public void markAllRead(UUID userId) {
        notificationRepository.markAllReadByUserId(userId);
    }

    @Transactional
    public void subscribePush(UUID userId, String endpoint, String p256dh, String auth) {
        User user = userRepository.findById(userId).orElseThrow(() -> new IllegalArgumentException("User not found"));

        pushSubscriptionRepository.deleteByEndpoint(endpoint);

        PushSubscription sub = PushSubscription.builder()
                .user(user)
                .endpoint(endpoint)
                .p256dh(p256dh)
                .auth(auth)
                .build();
        pushSubscriptionRepository.save(sub);
    }

    @Transactional
    public void unsubscribePush(String endpoint, UUID userId) {
        pushSubscriptionRepository.findByEndpoint(endpoint).ifPresent(sub -> {
            if (sub.getUser().getId().equals(userId)) {
                pushSubscriptionRepository.delete(sub);
            }
        });
    }
}
