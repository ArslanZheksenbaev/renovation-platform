package kz.stroycheck.design.entity;

import jakarta.persistence.*;
import java.io.Serializable;
import java.util.UUID;
import lombok.*;

/** Final material of a category in a generation: the only source of the material list for the estimate (TZ-10). */
@Entity
@Table(name = "design_generation_materials")
@IdClass(DesignGenerationMaterial.Key.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DesignGenerationMaterial {

    @Id
    @Column(name = "generation_id", nullable = false, updatable = false)
    private UUID generationId;

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, updatable = false, length = 20)
    private DesignMaterialCategory category;

    @Column(name = "material_code", nullable = false, length = 64)
    private String materialCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 10)
    private DesignMaterialSource source;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {
        private UUID generationId;
        private DesignMaterialCategory category;
    }
}
