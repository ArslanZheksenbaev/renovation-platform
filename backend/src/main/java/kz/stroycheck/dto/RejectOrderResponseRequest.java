package kz.stroycheck.dto;

import jakarta.validation.constraints.Size;

/**
 * Customer rejects a brigade's response (TZ-4).
 */
public record RejectOrderResponseRequest(
        @Size(max = 500, message = "Reason must be at most 500 characters") String reason) {}
