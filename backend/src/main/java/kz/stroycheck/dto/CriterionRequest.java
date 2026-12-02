package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Acceptance criterion definition set by the customer.
 */
public record CriterionRequest(
        @NotBlank(message = "Criterion text is required")
                @Size(max = 300, message = "Criterion text must be at most 300 characters")
                String text,
        boolean photoRequired) {}
