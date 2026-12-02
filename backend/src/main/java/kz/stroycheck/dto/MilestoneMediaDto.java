package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.entity.MediaType;

/**
 * DTO for milestone media files.
 */
public record MilestoneMediaDto(
        UUID id,
        UUID milestoneId,
        UUID uploadedBy,
        String fileUrl,
        MediaType mediaType,
        Long fileSizeBytes,
        OffsetDateTime createdAt,
        UUID criterionId,
        String sha256,
        OffsetDateTime exifTakenAt,
        /* EXIF date is missing or earlier than the upload by more than 24h */
        boolean exifWarning) {}
