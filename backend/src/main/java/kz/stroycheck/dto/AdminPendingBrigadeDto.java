package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.Specialization;

/**
 * Brigade awaiting verification, as the admin reviews it: contacts plus
 * short-lived presigned links to the uploaded verification documents.
 */
public record AdminPendingBrigadeDto(
        UUID id,
        UUID userId,
        String fullName,
        String email,
        String phone,
        String city,
        String avatarUrl,
        String description,
        Integer experienceYears,
        List<Specialization> specializations,
        List<String> verificationDocUrls,
        Boolean isVerified,
        OffsetDateTime createdAt) {}
