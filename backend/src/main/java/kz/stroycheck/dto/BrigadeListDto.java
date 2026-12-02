package kz.stroycheck.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.Specialization;

/**
 * Lightweight brigade DTO for catalog listings.
 */
public record BrigadeListDto(
        UUID id,
        UUID userId,
        String fullName,
        String city,
        String avatarUrl,
        List<Specialization> specializations,
        Boolean isVerified,
        BigDecimal rating,
        Integer totalOrders,
        Integer experienceYears) {}
