package kz.stroycheck.entity;

/**
 * Status of a direct stage payment.
 */
public enum StagePaymentStatus {
    /** Milestone is not accepted yet. */
    NOT_DUE,
    /** Milestone accepted — customer should pay the brigade. */
    DUE,
    /** Customer says the money was sent. */
    MARKED_PAID,
    /** Brigade confirmed receipt (or auto-confirmed / admin decision). */
    CONFIRMED,
    /** Brigade says the money did not arrive. */
    DISPUTED
}
