package kz.stroycheck.entity;

/**
 * Status of a generated contract through the signing lifecycle.
 */
public enum ContractStatus {
    /** Contract created as a draft, awaiting customer and brigadier to fill fields. */
    PENDING_FILLING,
    /** Both parties have filled their fields, ready to build PDF. */
    READY_FOR_GENERATION,
    /** Sent for signing, waiting for at least one party. */
    PENDING_SIGN,
    /** Customer has signed, awaiting brigade signature. */
    CUSTOMER_SIGNED,
    /** Brigade has signed, awaiting customer signature. */
    BRIGADE_SIGNED,
    /** Both parties signed — contract is fully executed. */
    FULLY_SIGNED,
    /** Contract was cancelled before full signing. */
    CANCELLED
}
