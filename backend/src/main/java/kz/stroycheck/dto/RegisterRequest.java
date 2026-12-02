package kz.stroycheck.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import kz.stroycheck.entity.UserRole;

/**
 * Registration request DTO.
 */
public record RegisterRequest(
        @NotBlank(message = "Email is required") @Email(message = "Invalid email format") String email,
        @NotBlank(message = "Phone is required")
                @Size(min = 12, max = 12, message = "Phone must be in +7XXXXXXXXXX format")
                String phone,
        @NotBlank(message = "Password is required")
                @Size(min = 8, max = 64, message = "Password must be between 8 and 64 characters")
                String password,
        @NotNull(message = "Role is required") UserRole role,
        @NotBlank(message = "Full name is required")
                @Size(min = 2, max = 255, message = "Name must be between 2 and 255 characters")
                String fullName,
        String city) {}
