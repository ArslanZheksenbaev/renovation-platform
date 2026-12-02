package kz.stroycheck.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.entity.ContractStatus;

/**
 * Response DTO for contract details.
 * {@code customerApproved} / {@code brigadeApproved}: the party approved the current {@code revision} (TZ-3).
 */
public record ContractDto(
        UUID id,
        UUID orderId,
        String number,
        Integer revision,

        // Customer
        String customerFullName,
        String customerIin,
        String customerPhone,
        String customerAddress,

        // Brigade
        String brigadeFullName,
        String brigadeIin,
        String brigadePhone,
        String brigadeCompanyName,

        // Terms
        String workDescription,
        String workAddress,
        String workCity,
        Long totalAmount,
        LocalDate startDate,
        LocalDate endDate,
        Integer warrantyMonths,
        BigDecimal penaltyPercent,
        String specialConditions,

        // Negotiation and signing
        ContractStatus status,
        boolean customerApproved,
        boolean brigadeApproved,
        Integer pdfRevision,
        String pdfSha256,
        boolean signedPdfAvailable,
        OffsetDateTime customerSignedAt,
        OffsetDateTime brigadeSignedAt,
        OffsetDateTime createdAt) {}
