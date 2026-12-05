package kz.stroycheck.entity;

/**
 * Status of a brigade's response to a published order (TZ-4).
 */
public enum OrderResponseStatus {
    /** Waits for the customer's decision. */
    PENDING,
    /** The customer chose this brigade. */
    SELECTED,
    /** The customer rejected the response. */
    REJECTED,
    /** The brigade withdrew the response. */
    WITHDRAWN,
    /** The order was taken off publication, cancelled or given to another brigade. */
    CLOSED,
    /** The publication period of the order expired. */
    EXPIRED
}
