package kz.stroycheck.design.estimate.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignRoomType;
import lombok.*;

/**
 * A consumption norm: an item for 1 unit of the amount of a catalog material ({@code materialCode}) or of a
 * category ({@code category}, preparation). Exactly one of the two is set (TZ-10, p. 4.6).
 */
@Entity
@Table(name = "estimate_recipes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EstimateRecipe {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "material_code", length = 64)
    private String materialCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", length = 20)
    private DesignMaterialCategory category;

    /** null: any room type. */
    @Enumerated(EnumType.STRING)
    @Column(name = "room_type", length = 20)
    private DesignRoomType roomType;

    /** null: any state of the room. */
    @Enumerated(EnumType.STRING)
    @Column(name = "room_condition", length = 20)
    private RoomCondition roomCondition;

    @Column(name = "item_code", nullable = false, length = 64)
    private String itemCode;

    @Column(name = "consumption", nullable = false, precision = 10, scale = 4)
    private BigDecimal consumption;

    @Column(name = "waste_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal wastePct;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
}
