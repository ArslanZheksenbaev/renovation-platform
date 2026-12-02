package kz.stroycheck.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Proposed amount (and optionally due date) of one milestone.
 *
 * @param dueDate {@code null} keeps the current due date
 */
public record SplitProposalItemRequest(
        @NotNull(message = "milestoneId is required") UUID milestoneId,
        @NotNull(message = "amount is required") @Min(value = 1, message = "Amount must be greater than 0") Long amount,
        LocalDate dueDate) {}
