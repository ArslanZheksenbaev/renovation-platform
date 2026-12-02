package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record PhoneConfirmRequest(
        @NotNull(message = "Verification id is required") UUID verificationId,
        @NotBlank(message = "Code is required") @Size(max = 16, message = "Invalid code") String code,
        @Size(max = 16, message = "Invalid code") String emailCode) {}
