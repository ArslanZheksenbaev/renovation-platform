package kz.stroycheck.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.Specialization;

/**
 * Full brigade profile DTO for detailed views.
 */
public record BrigadeDto(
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
        List<String> portfolioUrls,
        Boolean isVerified,
        OffsetDateTime verifiedAt,
        BigDecimal rating,
        Integer totalOrders,
        Long totalEarned,
        OffsetDateTime createdAt,
        // Only the count: the documents themselves are private (admin sees them via /admin/brigades/pending)
        Integer verificationDocsCount) {}
