package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.*;

/**
 * Order entity — represents a construction project paid per milestone (direct stage payments).
 * <p>
 * All monetary amounts are stored in tenge (KZT) as Long values.
 * Orders follow a state machine: DRAFT → PENDING_BRIGADE → ACTIVE → IN_PROGRESS → COMPLETED.
 * </p>
 */
@Entity
@Table(name = "orders")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Order extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private User customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brigade_id")
    private User brigade;

    @Column(name = "title", nullable = false, length = 500)
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "address", nullable = false, columnDefinition = "TEXT")
    private String address;

    @Column(name = "city", nullable = false, length = 100)
    private String city;

    @Column(name = "total_amount", nullable = false)
    private Long totalAmount;

    @Builder.Default
    /** Used only in ESCROW payment mode; not exposed in the API. */
    @Column(name = "escrow_amount")
    private Long escrowAmount = 0L;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status")
    private OrderStatus status = OrderStatus.DRAFT;

    @Column(name = "contract_url", columnDefinition = "TEXT")
    private String contractUrl;

    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "cancelled_at")
    private OffsetDateTime cancelledAt;

    @Column(name = "cancellation_reason", columnDefinition = "TEXT")
    private String cancellationReason;

    @Builder.Default
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<Milestone> milestones = new ArrayList<>();

    /**
     * Revision of the milestone split. Grows every time the milestones are replaced or a split proposal is
     * accepted; the brigade accepts the order only for the revision it saw.
     */
    @Builder.Default
    @Column(name = "milestones_revision", nullable = false)
    private Integer milestonesRevision = 1;

    /** Specializations needed for the order (1-3 values to publish it); used to match the feed (TZ-4). */
    @Builder.Default
    @Column(name = "specializations")
    @Convert(converter = SpecializationArrayConverter.class)
    private List<Specialization> specializations = new ArrayList<>();

    /** When the order was last published. */
    @Column(name = "published_at")
    private OffsetDateTime publishedAt;

    /** Until when the order stays in the feed. */
    @Column(name = "publication_expires_at")
    private OffsetDateTime publicationExpiresAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}
