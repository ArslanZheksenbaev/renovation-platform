package kz.stroycheck.design.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import lombok.*;

/** Finishing material of the catalog. {@code promptEn} describes it to the image model. */
@Entity
@Table(name = "design_materials")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DesignMaterial {

    @Id
    @Column(name = "code", length = 64)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 20)
    private DesignMaterialCategory category;

    @Column(name = "name_ru", nullable = false)
    private String nameRu;

    @Column(name = "prompt_en", nullable = false, length = 500)
    private String promptEn;

    /** M2, M or PCS (used by the estimate, TZ-10). */
    @Column(name = "unit", nullable = false, length = 10)
    private String unit;

    @Builder.Default
    @Column(name = "active", nullable = false)
    private boolean active = true;

    /** What the estimate multiplies by {@link #qtyRate} to get the amount of the material (TZ-10, p. 4.2). */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "qty_basis", nullable = false, length = 20)
    private DesignQtyBasis qtyBasis = DesignQtyBasis.FLOOR_AREA;

    @Builder.Default
    @Column(name = "qty_rate", nullable = false, precision = 6, scale = 3)
    private BigDecimal qtyRate = BigDecimal.ONE;
}
