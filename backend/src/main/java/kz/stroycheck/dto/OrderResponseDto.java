package kz.stroycheck.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.OrderResponseStatus;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.Specialization;

/**
 * Brigade's response to a published order (TZ-4).
 *
 * @param agreesWithCustomerSplit {@code true} when the brigade agrees with the customer's split ({@code items} is
 *                                empty then)
 * @param stale                   {@code true} for a PENDING response made for older milestones (cannot be chosen)
 */
public record OrderResponseDto(
        UUID id,
        UUID orderId,
        String orderTitle,
        String orderCity,
        Long orderTotalAmount,
        OrderStatus orderStatus,
        Brigade brigade,
        boolean agreesWithCustomerSplit,
        List<Item> items,
        String comment,
        OrderResponseStatus status,
        boolean stale,
        Integer baseRevision,
        String decisionReason,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        OffsetDateTime decidedAt) {

    /** Brigade card shown to the customer. */
    public record Brigade(
            UUID userId,
            UUID profileId,
            String fullName,
            String avatarUrl,
            Boolean isVerified,
            BigDecimal rating,
            int reviewsCount,
            int totalOrders,
            Integer experienceYears,
            List<Specialization> specializations) {}

    /** Value of one milestone before and after the brigade's change (same shape as {@code SplitProposalDto.Item}). */
    public record Item(
            UUID milestoneId, String title, Long oldAmount, Long amount, LocalDate oldDueDate, LocalDate dueDate) {}
}
