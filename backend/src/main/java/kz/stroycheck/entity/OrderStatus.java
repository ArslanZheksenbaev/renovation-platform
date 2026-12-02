package kz.stroycheck.entity;

/**
 * Order lifecycle statuses.
 */
public enum OrderStatus {
    /** Draft - can be edited. */
    DRAFT,
    /** Published: brigades see the order in the feed and respond to it (TZ-4). */
    PUBLISHED,
    /** Awaiting brigade confirmation. */
    PENDING_BRIGADE,
    /** Brigade accepted the order, work has not started yet. */
    ACTIVE,
    /** Work has started (first milestone submitted). */
    IN_PROGRESS,
    /** There is an open dispute. */
    DISPUTED,
    /** All milestones confirmed, work completed. */
    COMPLETED,
    /** Order cancelled. */
    CANCELLED
}
