package kz.stroycheck.entity;

/**
 * Types of records in the append-only milestone journal ({@code milestone_events}).
 */
public enum MilestoneEventType {
    MEDIA_UPLOADED,
    SUBMITTED,
    REVIEWED,
    CONFIRMED,
    AUTO_CONFIRMED,
    REWORK_REQUESTED,
    REWORK_OVERDUE,
    DISPUTE_OPENED,
    DISPUTE_RESOLVED,
    PAYMENT_DUE,
    PAYMENT_MARKED_PAID,
    PAYMENT_CONFIRMED,
    PAYMENT_DISPUTED,
    PAYMENT_AMOUNT_CHANGED
}
