package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.entity.UserRole;

/**
 * User DTO for API responses (no sensitive data).
 */
public record UserDto(
        UUID id,
        String email,
        String phone,
        String fullName,
        UserRole role,
        String city,
        String avatarUrl,
        Boolean isEmailVerified,
        OffsetDateTime createdAt,
        Boolean isPhoneVerified) {}
