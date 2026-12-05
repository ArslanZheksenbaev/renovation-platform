package kz.stroycheck.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import kz.stroycheck.config.KafkaConfig;
import kz.stroycheck.entity.PushSubscription;
import kz.stroycheck.kafka.event.PushNotificationEvent;
import kz.stroycheck.repository.PushSubscriptionRepository;
import kz.stroycheck.service.WebPushService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class PushNotificationConsumer {

    private final ObjectMapper objectMapper;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final WebPushService webPushService;

    @KafkaListener(topics = KafkaConfig.PUSH_NOTIFICATIONS_TOPIC, groupId = "stroycheck-push-group")
    public void consume(String payload) {
        try {
            PushNotificationEvent event = objectMapper.readValue(payload, PushNotificationEvent.class);
            log.info("Received PushNotificationEvent for userId={}", event.userId());

            List<PushSubscription> subscriptions = pushSubscriptionRepository.findByUserId(event.userId());
            if (subscriptions.isEmpty()) {
                log.debug("No push subscriptions found for userId={}", event.userId());
                return;
            }

            for (PushSubscription sub : subscriptions) {
                webPushService.sendPush(sub, event.title(), event.body(), event.link());
            }

        } catch (Exception e) {
            log.error("Failed to process PushNotificationEvent: {}", e.getMessage());
            throw new RuntimeException("PushNotificationEvent processing failed", e);
        }
    }
}
