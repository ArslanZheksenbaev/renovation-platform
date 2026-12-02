package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ReviewDto(
        UUID id,
        UUID orderId,
        UUID reviewerId,
        String reviewerName,
        UUID revieweeId,
        Short rating,
        String comment,
        OffsetDateTime createdAt) {}
