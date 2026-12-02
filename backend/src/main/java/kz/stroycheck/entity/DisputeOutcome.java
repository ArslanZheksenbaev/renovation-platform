package kz.stroycheck.entity;

/**
 * Decision of the admin on a dispute.
 */
public enum DisputeOutcome {
    /** MILESTONE dispute: the milestone is accepted. */
    ACCEPTED,
    /** MILESTONE dispute: the milestone is accepted with a lower stage payment amount. */
    PARTIAL,
    /** MILESTONE dispute: the brigade must rework the milestone until a deadline. */
    REWORK_REQUIRED,
    /** PAYMENT dispute: the money was received. */
    PAYMENT_RECEIVED,
    /** PAYMENT dispute: there was no payment, the stage payment is DUE again. */
    PAYMENT_NOT_RECEIVED
}
