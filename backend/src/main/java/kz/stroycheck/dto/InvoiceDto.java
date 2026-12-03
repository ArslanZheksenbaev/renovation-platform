package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.entity.InvoiceStatus;

public record InvoiceDto(
        UUID id,
        UUID milestoneId,
        UUID orderId,
        String kaspiInvoiceId,
        Long amount,
        InvoiceStatus status,
        OffsetDateTime expiresAt,
        OffsetDateTime paidAt,
        OffsetDateTime createdAt) {}
