package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.entity.UserRole;

/**
 * Authentication response containing tokens and user info.
 */
public record AuthResponse(String accessToken, String refreshToken, UserProfile user) {
    public record UserProfile(
            UUID id,
            String email,
            String phone,
            String fullName,
            UserRole role,
            String city,
            String avatarUrl,
            Boolean isEmailVerified,
            Boolean isVerified,
            OffsetDateTime createdAt,
            Boolean hasPassword,
            Boolean googleLinked,
            Boolean isPhoneVerified) {}
}
