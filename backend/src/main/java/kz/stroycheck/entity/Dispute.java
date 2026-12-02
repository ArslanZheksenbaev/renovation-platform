package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.*;

/**
 * Dispute entity — represents a conflict between customer and brigade
 * regarding a specific milestone.
 * <p>
 * Lifecycle: OPEN → NEGOTIATING (48h) → MODERATING → RESOLVED → CLOSED.
 * </p>
 */
@Entity
@Table(name = "disputes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Dispute extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "milestone_id", nullable = false)
    private Milestone milestone;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "raised_by", nullable = false)
    private User raisedBy;

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(name = "evidence_urls")
    @Convert(converter = StringArrayConverter.class)
    private List<String> evidenceUrls;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status")
    private DisputeStatus status = DisputeStatus.OPEN;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "dispute_type", nullable = false, length = 20)
    private DisputeType type = DisputeType.MILESTONE;

    @Column(name = "resolution_notes", columnDefinition = "TEXT")
    private String resolutionNotes;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", length = 30)
    private DisputeOutcome outcome;

    /** New stage payment amount for PARTIAL. */
    @Column(name = "partial_amount", precision = 14, scale = 2)
    private java.math.BigDecimal partialAmount;

    /** Deadline for REWORK_REQUIRED. */
    @Column(name = "rework_due_at")
    private OffsetDateTime reworkDueAt;

    /** Disputed acceptance criteria. */
    @Builder.Default
    @ManyToMany
    @JoinTable(
            name = "dispute_criteria",
            joinColumns = @JoinColumn(name = "dispute_id"),
            inverseJoinColumns = @JoinColumn(name = "criterion_id"))
    private java.util.Set<MilestoneCriterion> criteria = new java.util.HashSet<>();

    @Column(name = "resolved_by")
    private UUID resolvedBy;

    @Column(name = "resolved_at")
    private OffsetDateTime resolvedAt;

    @Builder.Default
    @OneToMany(mappedBy = "dispute", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt ASC")
    private List<DisputeMessage> messages = new ArrayList<>();
}
