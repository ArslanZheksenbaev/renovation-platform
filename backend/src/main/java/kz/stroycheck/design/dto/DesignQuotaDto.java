package kz.stroycheck.design.dto;

import java.time.OffsetDateTime;
import kz.stroycheck.design.entity.DesignPlan;

public record DesignQuotaDto(
        DesignPlan plan,
        int limit,
        int used,
        int remaining,
        OffsetDateTime periodEndsAt,
        OffsetDateTime subscriptionEndsAt,
        long activeGenerations,
        int maxActiveGenerations) {}
