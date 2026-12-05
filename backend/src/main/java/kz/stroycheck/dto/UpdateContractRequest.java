package kz.stroycheck.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Edit of a contract draft (TZ-3, p. 4.5). {@code null} means "do not change", an empty string clears a text field.
 * Customer fields can be changed only by the customer, brigade fields only by the brigade, terms by both.
 */
public record UpdateContractRequest(
        @NotNull(message = "baseRevision is required") Integer baseRevision,
        @Size(max = 1000) String comment,

        // Customer
        @Size(max = 255) String customerFullName,
        @Pattern(regexp = "^$|\\d{12}", message = "IIN must be 12 digits") String customerIin,
        @Size(max = 1000) String customerAddress,

        // Brigade
        @Size(max = 255) String brigadeFullName,
        @Pattern(regexp = "^$|\\d{12}", message = "IIN must be 12 digits") String brigadeIin,
        @Size(max = 255) String brigadeCompanyName,

        // Terms (both parties)
        @Size(max = 5000) String workDescription,
        @Size(max = 1000) String workAddress,
        @Size(max = 100) String workCity,
        LocalDate startDate,
        LocalDate endDate,
        @Min(1) @Max(120) Integer warrantyMonths,
        @DecimalMin("0.00") @DecimalMax("5.00") BigDecimal penaltyPercent,
        @Size(max = 5000) String specialConditions) {}
