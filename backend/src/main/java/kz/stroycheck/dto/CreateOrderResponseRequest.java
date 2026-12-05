package kz.stroycheck.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Brigade's response to a published order (TZ-4): agreement with the customer's split or its own split of the same
 * amount.
 *
 * @param baseRevision {@code OrderFeedDto.milestonesRevision} the brigade saw
 * @param items        the brigade's own split for every milestone; {@code null} or empty means agreement with the
 *                     customer's split
 */
public record CreateOrderResponseRequest(
        @NotNull(message = "baseRevision is required") Integer baseRevision,
        @Valid List<SplitProposalItemRequest> items,
        @Size(max = 1000, message = "Comment must be at most 1000 characters") String comment) {}
