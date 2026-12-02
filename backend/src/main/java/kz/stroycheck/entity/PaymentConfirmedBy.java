package kz.stroycheck.entity;

/**
 * Who moved a stage payment to CONFIRMED.
 */
public enum PaymentConfirmedBy {
    /** Brigade pressed "Received". */
    BRIGADE,
    /** Auto-confirmed after the brigade stayed silent. */
    AUTO,
    /** Admin decision on a payment dispute. */
    ADMIN,
    /** Filled by migration V16 for orders completed before stage payments existed. */
    MIGRATION
}
