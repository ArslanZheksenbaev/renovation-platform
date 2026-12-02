package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Return the contract to negotiation; the reason is shown to the other party. */
public record ReopenContractRequest(@NotBlank(message = "reason is required") @Size(max = 1000) String reason) {}
