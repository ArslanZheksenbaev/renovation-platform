package kz.stroycheck.entity;

/**
 * Escrow transaction types.
 */
public enum EscrowType {
    /** Depositing funds to escrow. */
    DEPOSIT,
    /** Escrow unlock for brigade after milestone confirmation. */
    RELEASE,
    /** Funds frozen during dispute. */
    FREEZE,
    /** Refund to customer. */
    REFUND
}
