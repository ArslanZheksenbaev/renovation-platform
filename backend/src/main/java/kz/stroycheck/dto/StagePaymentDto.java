package kz.stroycheck.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.entity.PaymentConfirmedBy;
import kz.stroycheck.entity.PaymentMethod;
import kz.stroycheck.entity.StagePaymentStatus;

/**
 * Stage payment for API responses.
 *
 * @param brigadeRequisites filled only for the customer and only while the payment is DUE
 */
public record StagePaymentDto(
        UUID id,
        UUID orderId,
        UUID milestoneId,
        String milestoneTitle,
        Integer milestoneSortOrder,
        BigDecimal amount,
        StagePaymentStatus status,
        PaymentMethod method,
        boolean hasReceipt,
        OffsetDateTime dueAt,
        OffsetDateTime markedPaidAt,
        OffsetDateTime confirmedAt,
        OffsetDateTime autoConfirmAt,
        PaymentConfirmedBy confirmedBy,
        BrigadeRequisitesDto brigadeRequisites) {}
