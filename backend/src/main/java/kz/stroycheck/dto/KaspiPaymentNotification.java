package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * DTO for incoming Kaspi payment webhook notifications.
 * <p>
 * TODO: Add additional fields from the actual Kaspi Business API spec
 * (e.g., amount, timestamp, signature) when real integration is done.
 * </p>
 */
public record KaspiPaymentNotification(@NotBlank(message = "kaspiInvoiceId is required") String kaspiInvoiceId) {}
