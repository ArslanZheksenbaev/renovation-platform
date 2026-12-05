package kz.stroycheck.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Brigade accepts the order.
 *
 * @param milestonesRevision {@code OrderDto.milestonesRevision} the brigade saw; if the customer changed the
 *                           milestones since then, the request fails with {@code ORDER_006} (409)
 */
public record AcceptOrderRequest(@NotNull(message = "milestonesRevision is required") Integer milestonesRevision) {}
