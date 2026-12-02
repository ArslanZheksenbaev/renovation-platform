package kz.stroycheck.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * Request DTO for assigning a brigade to an order.
 */
public record AssignBrigadeRequest(@NotNull(message = "Brigade ID is required") UUID brigadeUserId) {}
