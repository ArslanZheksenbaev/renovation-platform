package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;

public record PushSubscriptionRequest(
        @NotBlank(message = "Endpoint is required") String endpoint,
        @NotBlank(message = "p256dh key is required") String p256dh,
        @NotBlank(message = "Auth key is required") String auth) {}
