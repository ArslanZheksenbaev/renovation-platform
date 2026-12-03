package kz.stroycheck.design.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.*;

/** Default material of a style for a category; {@code roomType == null} applies to every room type. */
@Entity
@Table(name = "design_style_materials")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DesignStyleMaterial {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "style_code", nullable = false, length = 32)
    private String styleCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 20)
    private DesignMaterialCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "room_type", length = 20)
    private DesignRoomType roomType;

    @Column(name = "material_code", nullable = false, length = 64)
    private String materialCode;
}
