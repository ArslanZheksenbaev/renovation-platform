package kz.stroycheck.entity;

/**
 * Escrow transaction processing statuses.
 */
public enum EscrowStatus {
    /** Transaction created, awaiting processing. */
    PENDING,
    /** Transaction successfully processed. */
    COMPLETED,
    /** Transaction failed with an error. */
    FAILED
}
