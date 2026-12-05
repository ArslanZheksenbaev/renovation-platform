package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.Immutable;

/**
 * Act of completed work for a milestone (TZ-3, section 6). One per milestone, never changed after generation;
 * the table is protected by a database trigger.
 */
@Entity
@Immutable
@Table(name = "milestone_acts")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MilestoneAct {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "milestone_id", nullable = false, unique = true, updatable = false)
    private UUID milestoneId;

    /** {contract number}-{milestone position}, e.g. SC-2026-000042-2. */
    @Column(name = "number", nullable = false, length = 40, updatable = false)
    private String number;

    @Enumerated(EnumType.STRING)
    @Column(name = "acceptance_method", nullable = false, length = 20, updatable = false)
    private AcceptanceMethod acceptanceMethod;

    @Column(name = "pdf_key", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String pdfKey;

    @Column(name = "sha256", nullable = false, length = 64, updatable = false)
    private String sha256;

    @Column(name = "generated_at", nullable = false, updatable = false)
    private OffsetDateTime generatedAt;
}
