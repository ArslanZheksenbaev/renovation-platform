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
import java.util.ArrayList;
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
 * Brigade's counter-proposal for the milestone split of an order in {@code PENDING_BRIGADE}.
 * <p>
 * The proposal changes only amounts (and optionally due dates) of the existing milestones; the order amount,
 * the milestones themselves and their criteria stay the same. It is bound to the milestone revision the brigade
 * saw ({@link #baseRevision}): if the customer changed the milestones afterwards, the proposal is superseded.
 * </p>
 */
@Entity
@Table(name = "milestone_split_proposals")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MilestoneSplitProposal extends BaseEntity {

    /** Item keys in {@link #items}. */
    public static final String KEY_MILESTONE_ID = "milestoneId";

    public static final String KEY_TITLE = "title";
    public static final String KEY_OLD_AMOUNT = "oldAmount";
    public static final String KEY_AMOUNT = "amount";
    public static final String KEY_OLD_DUE_DATE = "oldDueDate";
    public static final String KEY_DUE_DATE = "dueDate";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id", nullable = false, updatable = false)
    private User author;

    /** {@code orders.milestones_revision} the brigade saw when proposing. */
    @Column(name = "base_revision", nullable = false, updatable = false)
    private Integer baseRevision;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private SplitProposalStatus status = SplitProposalStatus.PENDING;

    /**
     * One entry per milestone in milestone order: {milestoneId, title, oldAmount, amount, oldDueDate, dueDate}.
     * A snapshot, so the history stays readable after the milestones change.
     */
    @Builder.Default
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "items", columnDefinition = "jsonb", nullable = false, updatable = false)
    private List<Map<String, String>> items = new ArrayList<>();

    @Column(name = "comment", columnDefinition = "TEXT", updatable = false)
    private String comment;

    /** Customer's reason when rejecting. */
    @Column(name = "decision_reason", columnDefinition = "TEXT")
    private String decisionReason;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;
}
