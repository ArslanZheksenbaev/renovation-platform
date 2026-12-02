package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Brigade says the stage payment did not arrive.
 */
public record DisputePaymentRequest(@NotBlank @Size(max = 2000) String reason) {}
