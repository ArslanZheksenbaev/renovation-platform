package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import lombok.*;

/**
 * Construction agreement between a customer and a brigade (TZ-3).
 * <p>
 * Both parties edit a shared draft ({@code PENDING_FILLING}); every change creates a new {@link #revision} and
 * resets both approvals ({@code isCustomerReady} / {@code isBrigadierReady} mean "approved the current revision").
 * When both approved the same revision, a bilingual PDF is generated and both parties sign it with an SMS code.
 * </p>
 */
@Entity
@Table(name = "contracts")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Contract extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    /** Human-readable number, e.g. SC-2026-000123 (TZ-3). */
    @Column(name = "number", nullable = false, unique = true, length = 30, updatable = false)
    private String number;

    /** Revision of the terms: grows on every change and on reopening (TZ-3, p. 4.5). */
    @Builder.Default
    @Column(name = "revision", nullable = false)
    private Integer revision = 1;

    // ── Customer details ─────────────────────────────────────────

    @Column(name = "customer_full_name", length = 255)
    private String customerFullName;

    @Column(name = "customer_iin", length = 12)
    private String customerIin;

    @Column(name = "customer_phone", length = 20)
    private String customerPhone;

    @Column(name = "customer_address", columnDefinition = "TEXT")
    private String customerAddress;

    @Builder.Default
    @Column(name = "is_customer_ready", nullable = false)
    private boolean isCustomerReady = false;

    // ── Brigade details ──────────────────────────────────────────

    @Column(name = "brigade_full_name", length = 255)
    private String brigadeFullName;

    @Column(name = "brigade_iin", length = 12)
    private String brigadeIin;

    @Column(name = "brigade_phone", length = 20)
    private String brigadePhone;

    @Column(name = "brigade_company_name", length = 255)
    private String brigadeCompanyName;

    @Builder.Default
    @Column(name = "is_brigadier_ready", nullable = false)
    private boolean isBrigadierReady = false;

    // ── Contract terms ───────────────────────────────────────────

    @Column(name = "work_description", columnDefinition = "TEXT")
    private String workDescription;

    @Column(name = "work_address", columnDefinition = "TEXT")
    private String workAddress;

    @Column(name = "work_city", length = 100)
    private String workCity;

    @Column(name = "total_amount")
    private Long totalAmount;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "special_conditions", columnDefinition = "TEXT")
    private String specialConditions;

    @Builder.Default
    @Column(name = "warranty_months")
    private Integer warrantyMonths = 12;

    @Builder.Default
    @Column(name = "penalty_percent", precision = 5, scale = 2)
    private BigDecimal penaltyPercent = new BigDecimal("0.50");

    // ── AI-generated text (bilingual) ────────────────────────────

    @Column(name = "generated_text_ru", columnDefinition = "TEXT")
    private String generatedTextRu;

    @Column(name = "generated_text_kz", columnDefinition = "TEXT")
    private String generatedTextKz;

    // ── PDF storage ──────────────────────────────────────────────

    @Column(name = "pdf_url", columnDefinition = "TEXT")
    private String pdfUrl;

    @Column(name = "pdf_key", columnDefinition = "TEXT")
    private String pdfKey;

    /** Revision the PDF for signing was built from. */
    @Column(name = "pdf_revision")
    private Integer pdfRevision;

    /** SHA-256 of the PDF for signing: this is the document the parties sign. */
    @Column(name = "pdf_sha256", length = 64)
    private String pdfSha256;

    /** Copy with signature stamps, built after FULLY_SIGNED. The PDF for signing is never overwritten. */
    @Column(name = "signed_pdf_key", columnDefinition = "TEXT")
    private String signedPdfKey;

    @Column(name = "signed_pdf_sha256", length = 64)
    private String signedPdfSha256;

    // ── Signing ──────────────────────────────────────────────────

    @Column(name = "customer_signed_at")
    private OffsetDateTime customerSignedAt;

    @Column(name = "brigade_signed_at")
    private OffsetDateTime brigadeSignedAt;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ContractStatus status = ContractStatus.PENDING_FILLING;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** Statuses after both approvals and before full signing: the contract can be returned to negotiation. */
    public boolean isReopenable() {
        return status == ContractStatus.READY_FOR_GENERATION
                || status == ContractStatus.PENDING_SIGN
                || status == ContractStatus.CUSTOMER_SIGNED
                || status == ContractStatus.BRIGADE_SIGNED;
    }

    /**
     * Back to negotiation (TZ-3, p. 4.5): signatures and approvals are reset and the revision grows, so SMS codes
     * issued for the previous revision are no longer accepted.
     */
    public void returnToNegotiation() {
        customerSignedAt = null;
        brigadeSignedAt = null;
        isCustomerReady = false;
        isBrigadierReady = false;
        revision = revision + 1;
        status = ContractStatus.PENDING_FILLING;
    }
}
