package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PhoneChangeRequest(
        @NotBlank(message = "Phone is required") @Size(max = 20, message = "Invalid phone number") String newPhone,
        @Size(max = 128, message = "Password is too long") String password) {}
