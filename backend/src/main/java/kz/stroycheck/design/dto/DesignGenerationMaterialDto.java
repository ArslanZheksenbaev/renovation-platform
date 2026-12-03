package kz.stroycheck.design.dto;

import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignMaterialSource;

/** A final material of a generation; {@code unit} is M2, M or PCS. */
public record DesignGenerationMaterialDto(
        DesignMaterialCategory category,
        String categoryName,
        String code,
        String name,
        String unit,
        DesignMaterialSource source) {}
