package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.UUID;

/**
 * Request DTO for disputing a milestone.
 *
 * @param criterionIds disputed acceptance criteria (optional)
 */
public record DisputeMilestoneRequest(
        @NotBlank(message = "Dispute description is required") String description, List<UUID> criterionIds) {

    public DisputeMilestoneRequest(String description) {
        this(description, null);
    }
}
