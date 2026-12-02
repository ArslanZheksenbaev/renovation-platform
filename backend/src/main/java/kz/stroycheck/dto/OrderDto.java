package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.Specialization;

/**
 * Full order DTO with milestones and participant info.
 */
public record OrderDto(
        UUID id,
        UUID customerId,
        String customerName,
        UUID brigadeId,
        String brigadeName,
        String title,
        String description,
        String address,
        String city,
        Long totalAmount,
        OrderStatus status,
        String contractUrl,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt,
        OffsetDateTime createdAt,
        List<MilestoneDto> milestones,
        /** Revision of the milestone split; the brigade sends it when accepting the order. */
        Integer milestonesRevision,
        List<Specialization> specializations,
        OffsetDateTime publishedAt,
        OffsetDateTime publicationExpiresAt,
        /** Number of PENDING responses; filled in only for the owner of a published order, otherwise null. */
        Integer responsesCount) {

    public OrderDto withResponsesCount(Integer count) {
        return new OrderDto(
                id,
                customerId,
                customerName,
                brigadeId,
                brigadeName,
                title,
                description,
                address,
                city,
                totalAmount,
                status,
                contractUrl,
                startedAt,
                completedAt,
                createdAt,
                milestones,
                milestonesRevision,
                specializations,
                publishedAt,
                publicationExpiresAt,
                count);
    }
}
