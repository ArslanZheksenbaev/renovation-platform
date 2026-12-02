package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.*;

/**
 * Milestone entity — represents a stage of construction work from the contract.
 * <p>
 * Each milestone has its own amount and goes through its own lifecycle:
 * PENDING → SUBMITTED → CONFIRMED (stage payment becomes DUE); SUBMITTED → REWORK → SUBMITTED when acceptance
 * criteria are not met; the 3rd refusal or an explicit request opens a dispute (DISPUTED).
 * Auto-confirmation occurs 48 hours after submission if not disputed.
 * </p>
 */
@Entity
@Table(name = "milestones")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Milestone extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Column(name = "title", nullable = false, length = 500)
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "amount", nullable = false)
    private Long amount;

    @Column(name = "percent_of_total", precision = 5, scale = 2)
    private BigDecimal percentOfTotal;

    @Builder.Default
    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder = 0;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status")
    private MilestoneStatus status = MilestoneStatus.PENDING;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "submitted_at")
    private OffsetDateTime submittedAt;

    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;

    @Column(name = "auto_confirm_at")
    private OffsetDateTime autoConfirmAt;

    @Column(name = "dispute_reason", columnDefinition = "TEXT")
    private String disputeReason;

    @Builder.Default
    @OneToMany(mappedBy = "milestone", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<MilestoneMedia> media = new ArrayList<>();

    @Builder.Default
    @OneToMany(mappedBy = "milestone", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<MilestoneCriterion> criteria = new ArrayList<>();

    /** Number of refusals (at least one criterion NOT_MET). The 3rd refusal opens a dispute. */
    @Builder.Default
    @Column(name = "rework_count", nullable = false)
    private Integer reworkCount = 0;

    /** Deadline set by the admin decision REWORK_REQUIRED. */
    @Column(name = "rework_due_at")
    private OffsetDateTime reworkDueAt;

    @Column(name = "rework_overdue_notified_at")
    private OffsetDateTime reworkOverdueNotifiedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}
