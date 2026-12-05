package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.OrderResponseStatus;
import kz.stroycheck.entity.Specialization;

/**
 * Published order in the brigade's feed (TZ-4). Never contains the address or the customer's contacts.
 *
 * @param responsesCount    active (PENDING) responses
 * @param responsesOpen     {@code false} when the response limit of the order is reached
 * @param myResponseStatus  status of the latest response of the current brigade, if any
 * @param customerFirstName first word of the customer's name
 */
public record OrderFeedListDto(
        UUID id,
        String title,
        String city,
        Long totalAmount,
        List<Specialization> specializations,
        int milestonesCount,
        OffsetDateTime publishedAt,
        OffsetDateTime publicationExpiresAt,
        int responsesCount,
        boolean responsesOpen,
        OrderResponseStatus myResponseStatus,
        String customerFirstName) {}
