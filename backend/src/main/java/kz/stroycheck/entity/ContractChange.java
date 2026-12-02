package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Append-only history of a contract: edits with a field diff, approvals, reopenings and signatures (TZ-3, p. 4.3).
 * The table is protected by a database trigger: UPDATE, DELETE and TRUNCATE fail.
 */
@Entity
@Immutable
@Table(name = "contract_changes")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ContractChange {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "contract_id", nullable = false, updatable = false)
    private UUID contractId;

    /** Contract revision after the action. */
    @Column(name = "revision", nullable = false, updatable = false)
    private Integer revision;

    /** Null for system actions. */
    @Column(name = "author_id", updatable = false)
    private UUID authorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "author_role", nullable = false, updatable = false, length = 20)
    private ContractParty authorRole;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = 20)
    private ContractChangeAction action;

    /** For EDITED: list of {field, oldValue, newValue}. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "changes", columnDefinition = "jsonb", updatable = false)
    private List<Map<String, String>> changes;

    @Column(name = "comment", columnDefinition = "TEXT", updatable = false)
    private String comment;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;
}
