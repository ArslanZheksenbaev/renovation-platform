package kz.stroycheck.entity;

/** How a milestone was accepted; printed into the act (TZ-3, p. 6.2). */
public enum AcceptanceMethod {
    /** The customer accepted it in the app. */
    MANUAL,
    /** Nobody answered within 48 hours after submission. */
    AUTO,
    /** An administrator's decision on a dispute (ACCEPTED or PARTIAL). */
    DISPUTE
}
