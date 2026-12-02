package kz.stroycheck.kafka.event;

import java.util.UUID;

public record PushNotificationEvent(UUID userId, String title, String body, String link) {}
