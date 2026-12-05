package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Message of the order conversation. Attachments carry presigned links only (object keys are never exposed).
 */
public record OrderMessageDto(
        UUID id,
        UUID senderId,
        String senderName,
        String senderRole,
        boolean mine,
        String text,
        List<Attachment> attachments,
        OffsetDateTime createdAt) {

    public record Attachment(UUID id, String url, String contentType, long sizeBytes) {}
}
