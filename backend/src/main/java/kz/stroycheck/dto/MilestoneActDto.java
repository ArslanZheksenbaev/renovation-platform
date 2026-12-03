package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.entity.AcceptanceMethod;

/** An act of completed work (TZ-3, section 6). */
public record MilestoneActDto(
        UUID id,
        UUID milestoneId,
        String milestoneTitle,
        String number,
        AcceptanceMethod acceptanceMethod,
        String sha256,
        OffsetDateTime generatedAt) {}
