package kz.stroycheck.design.entity;

import lombok.Getter;

/** Finishing categories of the material catalog (furniture and decor are not materials). */
@Getter
public enum DesignMaterialCategory {
    FLOOR("Пол"),
    WALLS("Стены"),
    CEILING("Потолок"),
    BASEBOARD("Плинтус"),
    LIGHTING("Освещение");

    private final String nameRu;

    DesignMaterialCategory(String nameRu) {
        this.nameRu = nameRu;
    }
}
