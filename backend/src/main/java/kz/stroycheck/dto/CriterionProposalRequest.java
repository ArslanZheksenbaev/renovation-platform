package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Brigade proposes a change of an existing criterion ({@code criterionId} set) or a new criterion.
 */
public record CriterionProposalRequest(
        UUID criterionId,
        @NotBlank(message = "Criterion text is required")
                @Size(max = 300, message = "Criterion text must be at most 300 characters")
                String text,
        Boolean photoRequired) {}
