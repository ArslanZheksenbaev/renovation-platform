package kz.stroycheck.design.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One design generation. The id is assigned by the application (the MinIO keys contain it before the insert).
 * References to the user, the style and the source generation are plain ids: the design module depends on
 * nothing but the id of the user.
 */
@Entity
@Table(name = "design_generations")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DesignGeneration {

    @Id
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private DesignGenerationStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "plan", nullable = false, length = 20)
    private DesignPlan plan;

    /** Quota period the generation was charged to; the refund goes to the same period. */
    @Column(name = "quota_period_key", nullable = false, length = 64)
    private String quotaPeriodKey;

    @Column(name = "quota_refunded", nullable = false)
    private boolean quotaRefunded;

    @Column(name = "style_code", nullable = false, length = 32)
    private String styleCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "room_type", nullable = false, length = 20)
    private DesignRoomType roomType;

    @Column(name = "user_prompt", length = 500)
    private String userPrompt;

    @Column(name = "room_length_m", nullable = false, precision = 5, scale = 2)
    private BigDecimal roomLengthM;

    @Column(name = "room_width_m", nullable = false, precision = 5, scale = 2)
    private BigDecimal roomWidthM;

    @Column(name = "room_height_m", nullable = false, precision = 4, scale = 2)
    private BigDecimal roomHeightM;

    @Column(name = "source_key", length = 512)
    private String sourceKey;

    @Column(name = "source_generation_id")
    private UUID sourceGenerationId;

    @Column(name = "result_key", length = 512)
    private String resultKey;

    @Column(name = "result_content_type", length = 100)
    private String resultContentType;

    @Column(name = "provider", length = 50)
    private String provider;

    @Column(name = "provider_model", length = 100)
    private String providerModel;

    /** The prompt sent to the image model (debugging, TZ-10); never returned by the API. */
    @Column(name = "final_prompt", columnDefinition = "TEXT")
    private String finalPrompt;

    @Builder.Default
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "not_in_catalog", nullable = false, columnDefinition = "jsonb")
    private List<String> notInCatalog = List.of();

    @Column(name = "error_code", length = 30)
    private String errorCode;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    @Column(name = "finished_at")
    private OffsetDateTime finishedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}
