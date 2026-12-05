package kz.stroycheck.design.dto;

import java.util.List;

public record DesignStyleDto(
        String code, String name, String description, String previewImage, List<DesignMaterialDto> materials) {}
