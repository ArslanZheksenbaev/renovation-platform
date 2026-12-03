package kz.stroycheck.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import kz.stroycheck.entity.CriterionResult;

/**
 * Customer's verdict on one criterion. A comment is mandatory for NOT_MET.
 */
public record CriterionReview(
        @NotNull UUID criterionId, @NotNull CriterionResult result, @Size(max = 2000) String comment) {}
