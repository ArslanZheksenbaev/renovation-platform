package kz.stroycheck.design.dto;

import kz.stroycheck.design.entity.DesignMaterialCategory;

/** A material of a style card. */
public record DesignMaterialDto(DesignMaterialCategory category, String categoryName, String code, String name) {}
