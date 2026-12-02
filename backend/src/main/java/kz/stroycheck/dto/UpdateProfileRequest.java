package kz.stroycheck.dto;

import jakarta.validation.constraints.Size;

/**
 * Request DTO for updating user profile.
 */
public record UpdateProfileRequest(
        @Size(min = 2, max = 255, message = "Name must be between 2 and 255 characters") String fullName,
        @Size(max = 100) String city,
        @Size(min = 12, max = 12, message = "IIN must contain 12 digits") String iin) {}
