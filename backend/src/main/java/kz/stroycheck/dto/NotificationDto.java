package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.entity.NotificationState;

public record NotificationDto(
        UUID id,
        NotificationState type,
        String title,
        String body,
        String link,
        boolean isRead,
        OffsetDateTime createdAt) {}
