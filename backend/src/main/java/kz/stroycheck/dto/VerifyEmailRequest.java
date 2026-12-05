package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;

public record VerifyEmailRequest(@NotBlank(message = "Token/Code is required") String token) {}
