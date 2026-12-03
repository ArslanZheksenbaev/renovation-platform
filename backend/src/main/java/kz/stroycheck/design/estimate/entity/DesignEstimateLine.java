package kz.stroycheck.design.estimate.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import lombok.*;

/** A line of the estimate with the name and the price of the moment of the calculation (TZ-10, p. 4.8). */
@Entity
@Table(name = "design_estimate_lines")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DesignEstimateLine {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "estimate_id", nullable = false)
    private DesignEstimate estimate;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 20)
    private DesignMaterialCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 10)
    private EstimateItemKind kind;

    @Column(name = "prep", nullable = false)
    private boolean prep;

    @Column(name = "from_prompt", nullable = false)
    private boolean fromPrompt;

    @Column(name = "design_material_code", length = 64)
    private String designMaterialCode;

    /** No foreign key: the snapshot outlives the deactivation of the item. */
    @Column(name = "item_code", nullable = false, length = 64)
    private String itemCode;

    @Column(name = "name_ru", nullable = false)
    private String nameRu;

    @Column(name = "unit", nullable = false, length = 10)
    private String unit;

    @Column(name = "quantity", nullable = false, precision = 12, scale = 2)
    private BigDecimal quantity;

    @Column(name = "unit_price")
    private Long unitPrice;

    @Column(name = "total")
    private Long total;

    @Enumerated(EnumType.STRING)
    @Column(name = "price_source", nullable = false, length = 10)
    private PriceSource priceSource;

    @Column(name = "price_shops")
    private Integer priceShops;

    @Column(name = "price_products")
    private Integer priceProducts;

    @Column(name = "price_min")
    private Long priceMin;

    @Column(name = "price_max")
    private Long priceMax;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
}
