package kz.stroycheck.entity;

/**
 * Status of a brigade's proposal to split the order amount between milestones differently.
 */
public enum SplitProposalStatus {
    /** Waiting for the customer's decision. */
    PENDING,
    /** The customer accepted it: milestones got the proposed amounts, the order became ACTIVE. */
    ACCEPTED,
    /** The customer rejected it; the order is still waiting for the brigade. */
    REJECTED,
    /** The brigade replaced it with a new proposal, accepted the customer's split or declined the order. */
    WITHDRAWN,
    /** The customer changed the milestones or cancelled the order before deciding. */
    SUPERSEDED
}
