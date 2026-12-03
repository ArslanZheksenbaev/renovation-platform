package kz.stroycheck.design.estimate.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.*;

/** A material or a work of the estimate directory (TZ-10, p. 4.3). */
@Entity
@Table(name = "estimate_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EstimateItem {

    @Id
    @Column(name = "code", length = 64)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 10)
    private EstimateItemKind kind;

    @Column(name = "name_ru", nullable = false)
    private String nameRu;

    /** M2, M, PCS, L or KG. */
    @Column(name = "unit", nullable = false, length = 10)
    private String unit;

    /** Category of the price parser (laminate, paint, ...), null for the items without a parser price. */
    @Column(name = "parser_category", length = 32)
    private String parserCategory;

    /** KZT per {@link #unit}. */
    @Column(name = "manual_price")
    private Long manualPrice;

    @Builder.Default
    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "updated_by")
    private UUID updatedBy;
}
