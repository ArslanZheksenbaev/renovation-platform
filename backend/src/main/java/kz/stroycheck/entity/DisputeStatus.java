package kz.stroycheck.entity;

/**
 * Dispute resolution lifecycle statuses.
 */
public enum DisputeStatus {
    /** Dispute created. */
    OPEN,
    /** Parties are negotiating (48 hours). */
    NEGOTIATING,
    /** Moderator is reviewing the dispute. */
    MODERATING,
    /** Dispute resolved. */
    RESOLVED,
    /** Dispute closed. */
    CLOSED
}
