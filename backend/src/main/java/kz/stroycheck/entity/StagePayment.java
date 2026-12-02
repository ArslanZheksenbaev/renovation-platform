package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.*;

/**
 * Record of a direct payment for one milestone.
 * <p>
 * The platform does not hold money: it only records when the stage became payable, when the customer
 * marked it as paid and when the brigade confirmed receipt.
 * Lifecycle: NOT_DUE → DUE → MARKED_PAID → CONFIRMED, or MARKED_PAID → DISPUTED.
 * </p>
 */
@Entity
@Table(name = "stage_payments")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StagePayment extends BaseEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "milestone_id", nullable = false, unique = true)
    private Milestone milestone;

    /** Amount in tenge. Copy of the milestone amount; changed only by a PARTIAL dispute resolution. */
    @Column(name = "amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private StagePaymentStatus status = StagePaymentStatus.NOT_DUE;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", length = 20)
    private PaymentMethod method;

    /** MinIO object key of the receipt (documents bucket, private). */
    @Column(name = "receipt_key", length = 500)
    private String receiptKey;

    @Column(name = "due_at")
    private OffsetDateTime dueAt;

    @Column(name = "marked_paid_at")
    private OffsetDateTime markedPaidAt;

    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;

    @Column(name = "auto_confirm_at")
    private OffsetDateTime autoConfirmAt;

    @Column(name = "auto_confirm_warned_at")
    private OffsetDateTime autoConfirmWarnedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "confirmed_by", length = 20)
    private PaymentConfirmedBy confirmedBy;

    @Column(name = "last_reminded_at")
    private OffsetDateTime lastRemindedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}
