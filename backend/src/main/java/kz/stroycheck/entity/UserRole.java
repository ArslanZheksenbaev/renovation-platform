package kz.stroycheck.entity;

/**
 * User roles in the StroyCheck platform.
 */
public enum UserRole {
    /** Customer - creates orders and confirms milestones. */
    CUSTOMER,
    /** Brigade - executes work and submits reports. */
    BRIGADE,
    /** Administrator - moderates disputes and verifies brigades. */
    ADMIN
}
