package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import kz.stroycheck.entity.DisputeOutcome;

/**
 * Admin decision on a dispute. The justification ({@code resolutionNotes}) is mandatory, it is shown to both
 * parties and written to the journal.
 *
 * @param confirmMilestone for a PAYMENT dispute — the money was received; for a MILESTONE dispute without
 *                         {@code outcome} — legacy shortcut for ACCEPTED
 * @param outcome          MILESTONE dispute: ACCEPTED, PARTIAL (needs {@code partialAmount}) or REWORK_REQUIRED
 *                         (needs {@code reworkDueAt})
 */
public record ResolveDisputeRequest(
        @NotBlank(message = "Resolution is required") String resolutionNotes,
        boolean confirmMilestone,
        DisputeOutcome outcome,
        BigDecimal partialAmount,
        OffsetDateTime reworkDueAt) {

    public ResolveDisputeRequest(String resolutionNotes, boolean confirmMilestone) {
        this(resolutionNotes, confirmMilestone, null, null, null);
    }
}
