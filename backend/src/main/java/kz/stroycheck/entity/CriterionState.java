package kz.stroycheck.entity;

/**
 * Lifecycle of a criterion definition (before the contract is signed).
 */
public enum CriterionState {
    /** Part of the agreed acceptance criteria. */
    ACTIVE,
    /** New criterion proposed by the brigade, waiting for the customer's decision. */
    PROPOSED
}
