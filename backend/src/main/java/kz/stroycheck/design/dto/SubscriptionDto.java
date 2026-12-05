package kz.stroycheck.design.dto;

import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignPlan;
import kz.stroycheck.design.entity.SubscriptionSource;

public record SubscriptionDto(
        UUID id,
        UUID userId,
        String email,
        DesignPlan plan,
        OffsetDateTime startsAt,
        OffsetDateTime endsAt,
        SubscriptionSource source,
        String comment,
        OffsetDateTime revokedAt,
        boolean active,
        OffsetDateTime createdAt) {}
