package kz.stroycheck.design.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record GrantSubscriptionRequest(
        @NotBlank @Email String email, @Min(1) @Max(366) int days, @Size(max = 500) String comment) {}
