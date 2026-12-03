package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record DisputeMessageDto(
        UUID id,
        UUID disputeId,
        UUID senderId,
        String senderName,
        String message,
        List<String> attachmentUrls,
        OffsetDateTime createdAt) {}
