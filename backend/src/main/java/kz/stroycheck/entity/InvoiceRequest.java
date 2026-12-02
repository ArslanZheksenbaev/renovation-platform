package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import lombok.*;

/**
 * Represents a payment request (invoice) issued via Kaspi Business API.
 * Created when a milestone is confirmed by the customer.
 */
@Entity
@Table(
        name = "invoices",
        uniqueConstraints = {@UniqueConstraint(name = "uk_invoices_milestone_id", columnNames = "milestone_id")})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InvoiceRequest extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "milestone_id", nullable = false, unique = true)
    private Milestone milestone;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Column(name = "kaspi_invoice_id", unique = true, length = 100)
    private String kaspiInvoiceId;

    @Column(name = "amount", nullable = false)
    private Long amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    @Builder.Default
    private InvoiceStatus status = InvoiceStatus.PENDING;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "paid_at")
    private OffsetDateTime paidAt;
}
