package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.Specialization;

/**
 * Lightweight order DTO for list views.
 */
public record OrderListDto(
        UUID id,
        String title,
        String city,
        Long totalAmount,
        OrderStatus status,
        String customerName,
        String brigadeName,
        OffsetDateTime createdAt,
        List<Specialization> specializations,
        OffsetDateTime publishedAt,
        OffsetDateTime publicationExpiresAt,
        /** Number of PENDING responses; filled in only for the customer's own published orders. */
        Integer responsesCount,
        /** Unread chat messages; filled in for the customer and the brigade in "My orders", null otherwise. */
        Integer unreadMessages) {

    public OrderListDto withResponsesCount(Integer count) {
        return new OrderListDto(
                id,
                title,
                city,
                totalAmount,
                status,
                customerName,
                brigadeName,
                createdAt,
                specializations,
                publishedAt,
                publicationExpiresAt,
                count,
                unreadMessages);
    }

    public OrderListDto withUnreadMessages(Integer unread) {
        return new OrderListDto(
                id,
                title,
                city,
                totalAmount,
                status,
                customerName,
                brigadeName,
                createdAt,
                specializations,
                publishedAt,
                publicationExpiresAt,
                responsesCount,
                unread);
    }
}
