package kz.stroycheck.kafka.event;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Stage payment status change. Published to Kafka topic {@code payment-events} after commit.
 *
 * @param type one of {@code payment.due}, {@code payment.marked_paid}, {@code payment.confirmed},
 *             {@code payment.disputed}
 * @param auto true when the payment was auto-confirmed by the scheduler
 */
public record PaymentEvent(
        String type, UUID paymentId, UUID orderId, UUID milestoneId, BigDecimal amount, boolean auto) {

    public static final String DUE = "payment.due";
    public static final String MARKED_PAID = "payment.marked_paid";
    public static final String CONFIRMED = "payment.confirmed";
    public static final String DISPUTED = "payment.disputed";
}
