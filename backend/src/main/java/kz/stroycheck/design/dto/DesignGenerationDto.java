package kz.stroycheck.design.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignPlan;
import kz.stroycheck.design.entity.DesignRoomType;

/** Full view of a generation (TZ-9, p. 5.5). {@code final_prompt} is never exposed. */
public record DesignGenerationDto(
        UUID id,
        DesignGenerationStatus status,
        DesignPlan plan,
        StyleRef style,
        DesignRoomType roomType,
        String prompt,
        Room room,
        String sourceUrl,
        String resultUrl,
        List<DesignGenerationMaterialDto> materials,
        List<String> notInCatalog,
        String errorCode,
        String errorMessage,
        OffsetDateTime createdAt,
        OffsetDateTime finishedAt) {

    public record StyleRef(String code, String name) {}

    public record Room(BigDecimal lengthM, BigDecimal widthM, BigDecimal heightM) {}
}
