package kz.stroycheck.config;

/**
 * How money moves between customer and brigade.
 */
public enum PaymentMode {
    /** Customer pays the brigade directly; the platform only records payment facts. */
    DIRECT,
    /** Platform holds the money (Kaspi invoices + webhooks). Kept for a future bank partnership. */
    ESCROW
}
