package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.DisputeStatus;
import kz.stroycheck.entity.DisputeType;

public record DisputeDto(
        UUID id,
        UUID orderId,
        UUID milestoneId,
        DisputeType type,
        UUID raisedById,
        String raisedByName,
        String description,
        List<String> evidenceUrls,
        DisputeStatus status,
        String resolutionNotes,
        OffsetDateTime resolvedAt,
        OffsetDateTime createdAt,
        List<DisputeMessageDto> messages,
        kz.stroycheck.entity.DisputeOutcome outcome,
        java.math.BigDecimal partialAmount,
        OffsetDateTime reworkDueAt,
        List<UUID> criterionIds) {}
