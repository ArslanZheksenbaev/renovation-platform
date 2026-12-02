package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Summary of the order conversation. {@code available=false} when the order has no brigade yet.
 */
public record OrderChatSummaryDto(
        boolean available, boolean canWrite, int unreadCount, OffsetDateTime lastMessageAt, Counterpart counterpart) {

    public record Counterpart(UUID userId, String name, String role) {}

    public static OrderChatSummaryDto unavailable() {
        return new OrderChatSummaryDto(false, false, 0, null, null);
    }
}
