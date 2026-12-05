package kz.stroycheck.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Brigade's response to a published order (TZ-4): either agreement with the customer's milestone split
 * ({@link #items} is {@code null}) or its own split of the same order amount.
 * <p>
 * Bound to the milestone revision the brigade saw ({@link #baseRevision}); when the customer changes the
 * milestones the response becomes stale (computed, not stored) until the brigade updates it.
 * </p>
 */
@Entity
@Table(name = "order_responses")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OrderResponse extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brigade_id", nullable = false, updatable = false)
    private User brigade;

    /** {@code orders.milestones_revision} the brigade saw. */
    @Column(name = "base_revision", nullable = false)
    private Integer baseRevision;

    /**
     * The brigade's own split, one entry per milestone in the format of
     * {@link MilestoneSplitProposal#getItems()}; {@code null} means agreement with the customer's split.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "items", columnDefinition = "jsonb")
    private List<Map<String, String>> items;

    @Column(name = "comment", columnDefinition = "TEXT")
    private String comment;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private OrderResponseStatus status = OrderResponseStatus.PENDING;

    /** Reason of the rejection or closing. */
    @Column(name = "decision_reason", columnDefinition = "TEXT")
    private String decisionReason;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;
}
