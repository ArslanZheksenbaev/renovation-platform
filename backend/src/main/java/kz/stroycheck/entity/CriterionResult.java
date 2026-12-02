package kz.stroycheck.entity;

/**
 * Result of checking one acceptance criterion of a milestone.
 */
public enum CriterionResult {
    /** Not checked yet (or reset after a resubmission). */
    PENDING,
    /** Customer accepted the criterion. */
    MET,
    /** Customer says the criterion is not met (comment required). */
    NOT_MET
}
