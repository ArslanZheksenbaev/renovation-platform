package kz.stroycheck.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import kz.stroycheck.entity.Specialization;

/**
 * Request DTO for creating a new order.
 */
public record CreateOrderRequest(
        @NotBlank(message = "Title is required") @Size(max = 500) String title,
        String description,
        @NotBlank(message = "Address is required") String address,
        @NotBlank(message = "City is required") @Size(max = 100) String city,
        @NotNull(message = "Amount is required") @Min(value = 1, message = "Amount must be greater than 0")
                Long totalAmount,
        @Size(max = 3, message = "At most 3 specializations") List<Specialization> specializations) {}
