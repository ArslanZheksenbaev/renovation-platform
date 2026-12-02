package kz.stroycheck.dto;

import java.util.List;

/**
 * Page of messages in ascending order; {@code hasMore} refers to the direction of the request.
 */
public record OrderMessagesPageDto(List<OrderMessageDto> items, boolean hasMore) {}
