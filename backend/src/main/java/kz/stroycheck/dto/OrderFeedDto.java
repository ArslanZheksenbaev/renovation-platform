package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.Specialization;

/**
 * Order as the brigade sees it before being chosen (TZ-4): no address and no customer contacts.
 *
 * @param milestones         milestones with criteria; the media list is always empty
 * @param milestonesRevision to be sent as {@code baseRevision} of a response
 * @param status             PUBLISHED, or another status when the brigade looks at the order through its response
 * @param myResponse         the latest response of the current brigade
 */
public record OrderFeedDto(
        UUID id,
        String title,
        String description,
        String city,
        Long totalAmount,
        List<Specialization> specializations,
        List<MilestoneDto> milestones,
        Integer milestonesRevision,
        OffsetDateTime publishedAt,
        OffsetDateTime publicationExpiresAt,
        OrderStatus status,
        int responsesCount,
        boolean responsesOpen,
        Customer customer,
        OrderResponseDto myResponse) {

    /** What the brigade may know about the customer. */
    public record Customer(String firstName, OffsetDateTime memberSince, long completedOrders) {}
}
