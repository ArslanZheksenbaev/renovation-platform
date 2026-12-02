package kz.stroycheck.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Brigade proposes another split of the order amount between the existing milestones.
 *
 * @param baseRevision {@code OrderDto.milestonesRevision} the brigade saw
 * @param items        one entry for every milestone of the order; the amounts must add up to the order amount
 */
public record CreateSplitProposalRequest(
        @NotNull(message = "baseRevision is required") Integer baseRevision,
        @Size(max = 1000, message = "Comment must be at most 1000 characters") String comment,
        @NotEmpty(message = "items are required") @Valid List<SplitProposalItemRequest> items) {}
