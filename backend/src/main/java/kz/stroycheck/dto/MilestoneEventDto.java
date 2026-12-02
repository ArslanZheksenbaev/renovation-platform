package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.entity.MilestoneEventType;

/**
 * Record of the append-only milestone journal.
 */
public record MilestoneEventDto(
        UUID id,
        UUID milestoneId,
        UUID actorId,
        MilestoneEventType type,
        Map<String, Object> payload,
        OffsetDateTime createdAt) {}
