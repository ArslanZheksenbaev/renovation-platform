package kz.stroycheck.design.estimate.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * The estimate of a generation: parameters, totals and the snapshot of the lines (TZ-10, p. 4.8). One per
 * generation; the references to the user and the generation are plain ids.
 */
@Entity
@Table(name = "design_estimates")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DesignEstimate {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "generation_id", nullable = false, updatable = false)
    private UUID generationId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tier", nullable = false, length = 10)
    private EstimateTier tier;

    @Column(name = "city", nullable = false, length = 100)
    private String city;

    @Enumerated(EnumType.STRING)
    @Column(name = "room_condition", nullable = false, length = 20)
    private RoomCondition roomCondition;

    @Column(name = "doors", nullable = false)
    private short doors;

    @Column(name = "windows", nullable = false)
    private short windows;

    @Column(name = "apron_length_m", precision = 5, scale = 2)
    private BigDecimal apronLengthM;

    @Builder.Default
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "excluded_categories", nullable = false, columnDefinition = "jsonb")
    private List<DesignMaterialCategory> excludedCategories = new ArrayList<>();

    @Column(name = "include_works", nullable = false)
    private boolean includeWorks;

    @Column(name = "include_reserve", nullable = false)
    private boolean includeReserve;

    @Column(name = "reserve_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal reservePct;

    @Column(name = "materials_coef", nullable = false, precision = 4, scale = 2)
    private BigDecimal materialsCoef;

    @Column(name = "works_coef", nullable = false, precision = 4, scale = 2)
    private BigDecimal worksCoef;

    @Column(name = "materials_total", nullable = false)
    private long materialsTotal;

    @Column(name = "works_total", nullable = false)
    private long worksTotal;

    @Column(name = "reserve_total", nullable = false)
    private long reserveTotal;

    @Column(name = "grand_total", nullable = false)
    private long grandTotal;

    @Column(name = "incomplete", nullable = false)
    private boolean incomplete;

    @Column(name = "prices_collected_at")
    private OffsetDateTime pricesCollectedAt;

    @Column(name = "calculated_at", nullable = false)
    private OffsetDateTime calculatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Builder.Default
    @OneToMany(mappedBy = "estimate", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<DesignEstimateLine> lines = new ArrayList<>();
}
