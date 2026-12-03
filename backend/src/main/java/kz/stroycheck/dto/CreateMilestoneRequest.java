package kz.stroycheck.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Request DTO for creating a single milestone.
 *
 * @param criteria acceptance criteria (at least one is required before the contract can be generated)
 */
public record CreateMilestoneRequest(
        @NotBlank(message = "Milestone title is required") String title,
        String description,
        @NotNull(message = "Milestone amount is required") @Min(value = 1, message = "Amount must be greater than 0")
                Long amount,
        BigDecimal percentOfTotal,
        @NotNull(message = "Sort order is required") Integer sortOrder,
        LocalDate dueDate,
        @Valid List<CriterionRequest> criteria) {

    public CreateMilestoneRequest(
            String title,
            String description,
            Long amount,
            BigDecimal percentOfTotal,
            Integer sortOrder,
            LocalDate dueDate) {
        this(title, description, amount, percentOfTotal, sortOrder, dueDate, null);
    }
}
