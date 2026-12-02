package kz.stroycheck.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.MilestoneStatus;

/**
 * Milestone DTO for API responses.
 */
public record MilestoneDto(
        UUID id,
        UUID orderId,
        String title,
        String description,
        Long amount,
        BigDecimal percentOfTotal,
        Integer sortOrder,
        MilestoneStatus status,
        LocalDate dueDate,
        OffsetDateTime submittedAt,
        OffsetDateTime confirmedAt,
        OffsetDateTime autoConfirmAt,
        OffsetDateTime createdAt,
        String disputeReason,
        List<MilestoneMediaDto> media,
        Integer reworkCount,
        OffsetDateTime reworkDueAt,
        List<CriterionDto> criteria) {}
