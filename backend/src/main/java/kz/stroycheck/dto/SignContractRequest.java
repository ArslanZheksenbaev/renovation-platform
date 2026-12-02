package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request to verify an SMS code for contract signing.
 */
public record SignContractRequest(
        @NotBlank(message = "SMS code is required")
                @Size(min = 6, max = 6, message = "SMS code must be exactly 6 digits")
                @Pattern(regexp = "\\d{6}", message = "SMS code must contain only digits")
                String smsCode) {}
