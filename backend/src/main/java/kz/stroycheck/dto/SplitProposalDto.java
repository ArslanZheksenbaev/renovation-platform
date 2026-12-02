package kz.stroycheck.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.SplitProposalStatus;

/**
 * Brigade's proposal of another milestone split.
 *
 * @param baseRevision milestone revision the proposal was made for
 * @param stale        {@code true} for a PENDING proposal made for an older revision (cannot be accepted)
 */
public record SplitProposalDto(
        UUID id,
        UUID orderId,
        UUID authorId,
        String authorName,
        Integer baseRevision,
        SplitProposalStatus status,
        String comment,
        String decisionReason,
        List<Item> items,
        OffsetDateTime createdAt,
        OffsetDateTime decidedAt,
        boolean stale) {

    /** Current (at proposal time) and proposed values of one milestone. */
    public record Item(
            UUID milestoneId, String title, Long oldAmount, Long amount, LocalDate oldDueDate, LocalDate dueDate) {}
}
