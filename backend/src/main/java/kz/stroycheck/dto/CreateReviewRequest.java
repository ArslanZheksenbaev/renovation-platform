package kz.stroycheck.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record CreateReviewRequest(
        @NotNull(message = "Order ID is required") UUID orderId,
        @NotNull(message = "Rating is required")
                @Min(value = 1, message = "Rating must be at least 1")
                @Max(value = 5, message = "Rating cannot be greater than 5")
                Short rating,
        String comment) {}
