package kz.stroycheck.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Payments of an order with a progress summary
 * ("accepted X of Y stages · paid N ₸ of M ₸").
 */
public record OrderPaymentsDto(
        List<StagePaymentDto> payments,
        BigDecimal paidAmount,
        BigDecimal totalAmount,
        long acceptedStages,
        long totalStages) {}
