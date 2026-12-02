package kz.stroycheck.entity;

/**
 * Milestone lifecycle statuses.
 */
public enum MilestoneStatus {
    /** Pending execution by brigade. */
    PENDING,
    /** Brigade submitted a report with photos. */
    SUBMITTED,
    /** Customer accepted the milestone - its stage payment becomes DUE. */
    CONFIRMED,
    /** A dispute is open for this milestone. */
    DISPUTED,
    /** Some acceptance criteria are not met: the brigade fixes and submits again (replaces REJECTED). */
    REWORK
}
