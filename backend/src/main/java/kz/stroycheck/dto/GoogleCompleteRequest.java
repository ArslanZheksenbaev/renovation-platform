package kz.stroycheck.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import kz.stroycheck.entity.UserRole;

/**
 * Profile step of the sign-up through Google. The email is taken from the ticket, not from the request.
 */
public record GoogleCompleteRequest(
        @NotBlank(message = "Signup ticket is required") String signupTicket,
        @NotNull(message = "Role is required") UserRole role,
        @NotBlank(message = "Phone is required")
                @Size(min = 12, max = 12, message = "Phone must be in +7XXXXXXXXXX format")
                String phone,
        @NotBlank(message = "Full name is required")
                @Size(min = 2, max = 255, message = "Name must be between 2 and 255 characters")
                String fullName,
        String city,
        @NotNull(message = "Terms must be accepted") @AssertTrue(message = "Terms must be accepted")
                Boolean acceptTerms) {}
