package kz.stroycheck.design.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "design_styles")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DesignStyle {

    @Id
    @Column(name = "code", length = 32)
    private String code;

    @Column(name = "name_ru", nullable = false, length = 100)
    private String nameRu;

    @Column(name = "description_ru", nullable = false, length = 500)
    private String descriptionRu;

    @Column(name = "prompt_en", nullable = false, length = 500)
    private String promptEn;

    @Column(name = "preview_image")
    private String previewImage;

    @Builder.Default
    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    @Builder.Default
    @Column(name = "active", nullable = false)
    private boolean active = true;
}
