package kz.stroycheck.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * Customer checks every pending criterion of a submitted milestone.
 */
public record ReviewMilestoneRequest(@NotEmpty @Valid List<CriterionReview> results) {}
