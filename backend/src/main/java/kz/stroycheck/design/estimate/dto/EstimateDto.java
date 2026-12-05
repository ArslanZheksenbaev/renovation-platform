package kz.stroycheck.design.estimate.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.estimate.entity.EstimateItemKind;
import kz.stroycheck.design.estimate.entity.PriceSource;

/** The estimate of a generation (TZ-10, p. 5.2). */
public record EstimateDto(
        UUID id,
        UUID generationId,
        long version,
        OffsetDateTime calculatedAt,
        OffsetDateTime pricesCollectedAt,
        boolean pricesOutdated,
        boolean incomplete,
        EstimateParams params,
        RoomDto room,
        List<CategoryDto> categories,
        List<String> notInCatalog,
        TotalsDto totals) {

    public record RoomDto(
            BigDecimal lengthM,
            BigDecimal widthM,
            BigDecimal heightM,
            BigDecimal floorAreaM2,
            BigDecimal wallAreaM2,
            BigDecimal ceilingAreaM2,
            BigDecimal perimeterM,
            BigDecimal baseboardLengthM) {}

    public record CategoryDto(
            DesignMaterialCategory category,
            String categoryName,
            BigDecimal measure,
            String measureUnit,
            long materialsTotal,
            long worksTotal,
            Long materialsPerUnit,
            Long worksPerUnit,
            List<LineDto> lines) {}

    public record LineDto(
            EstimateItemKind kind,
            String itemCode,
            String name,
            String designMaterialCode,
            boolean prep,
            boolean fromPrompt,
            BigDecimal quantity,
            String unit,
            Long unitPrice,
            Long total,
            PriceSource priceSource,
            PriceInfoDto priceInfo) {}

    public record PriceInfoDto(int shops, int products, long min, long max) {}

    public record TotalsDto(long materials, long works, long reserve, long grand, long rangeFrom, long rangeTo) {}
}
