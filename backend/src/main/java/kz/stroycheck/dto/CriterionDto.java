package kz.stroycheck.dto;

import java.util.UUID;
import kz.stroycheck.entity.CriterionResult;
import kz.stroycheck.entity.CriterionState;

/**
 * Acceptance criterion of a milestone.
 */
public record CriterionDto(
        UUID id,
        UUID milestoneId,
        String text,
        boolean photoRequired,
        CriterionResult result,
        String comment,
        Integer sortOrder,
        CriterionState state,
        String proposedText,
        Boolean proposedPhotoRequired) {}
