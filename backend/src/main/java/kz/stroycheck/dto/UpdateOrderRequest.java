package kz.stroycheck.dto;

import jakarta.validation.constraints.Size;
import java.util.List;
import kz.stroycheck.entity.Specialization;

/**
 * Request DTO for updating an order (only DRAFT status).
 */
public record UpdateOrderRequest(
        String title,
        String description,
        String address,
        String city,
        Long totalAmount,
        @Size(max = 3, message = "At most 3 specializations") List<Specialization> specializations) {}
