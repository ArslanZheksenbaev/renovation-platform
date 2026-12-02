package kz.stroycheck.entity;

import jakarta.persistence.*;
import lombok.*;

/**
 * Acceptance criterion of a milestone (TZ-2).
 * <p>
 * Defined by the customer when milestones are created; the brigade may propose changes before the contract is
 * signed. The criteria are printed into the contract PDF and frozen once the contract is FULLY_SIGNED.
 * </p>
 */
@Entity
@Table(name = "milestone_criteria")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MilestoneCriterion extends BaseEntity {

    public static final int MAX_TEXT_LENGTH = 300;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "milestone_id", nullable = false)
    private Milestone milestone;

    @Column(name = "text", nullable = false, length = MAX_TEXT_LENGTH)
    private String text;

    @Builder.Default
    @Column(name = "photo_required", nullable = false)
    private boolean photoRequired = false;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "result", nullable = false, length = 20)
    private CriterionResult result = CriterionResult.PENDING;

    /** Customer's comment for NOT_MET (mandatory) or MET. */
    @Column(name = "comment", columnDefinition = "TEXT")
    private String comment;

    @Builder.Default
    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder = 0;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 20)
    private CriterionState state = CriterionState.ACTIVE;

    /** Brigade's proposed new wording of an ACTIVE criterion (null if there is no proposal). */
    @Column(name = "proposed_text", length = MAX_TEXT_LENGTH)
    private String proposedText;

    @Column(name = "proposed_photo_required")
    private Boolean proposedPhotoRequired;

    public boolean hasProposal() {
        return state == CriterionState.PROPOSED || proposedText != null;
    }
}
