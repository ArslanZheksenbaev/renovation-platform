package kz.stroycheck.design.estimate.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.design.estimate.entity.EstimateItemKind;
import kz.stroycheck.design.estimate.entity.PriceSource;

/** DTOs of the estimate administration (TZ-10, p. 5.4). */
public final class AdminEstimateDtos {

    private AdminEstimateDtos() {}

    /** {@code effectivePrice} is the price now (the median for the parser one), null if there is none. */
    public record ItemDto(
            String code,
            EstimateItemKind kind,
            String nameRu,
            String unit,
            String parserCategory,
            Long manualPrice,
            boolean active,
            Long effectivePrice,
            PriceSource effectiveSource,
            OffsetDateTime updatedAt) {}

    public record ManualPriceRequest(Long manualPrice) {}

    public record ParserPriceDto(
            String category,
            BigDecimal median,
            BigDecimal min,
            BigDecimal max,
            int nSources,
            int nProducts,
            Map<String, BigDecimal> perSiteMedian,
            String runId,
            OffsetDateTime collectedAt,
            OffsetDateTime updatedAt,
            boolean outdated) {}

    public record PriceDto(BigDecimal median, BigDecimal min, BigDecimal max, int nSources, int nProducts) {}

    public enum ImportStatus {
        APPLIED,
        SKIPPED_LOW_SOURCES,
        SKIPPED_OLDER,
        UNKNOWN_CATEGORY,
        UNCHANGED
    }

    public record ImportCategoryDto(
            String category,
            @JsonProperty("old") PriceDto oldPrice,
            @JsonProperty("new") PriceDto newPrice,
            BigDecimal changePct,
            ImportStatus status) {}

    public record ImportResultDto(
            String runId,
            OffsetDateTime collectedAt,
            boolean applied,
            List<ImportCategoryDto> categories,
            List<String> warnings) {}

    public record ImportHistoryDto(
            UUID id,
            String runId,
            String parserVersion,
            OffsetDateTime collectedAt,
            OffsetDateTime importedAt,
            UUID importedBy,
            String importedByName) {}

    public record RegionDto(String city, BigDecimal materialsCoef, BigDecimal worksCoef) {}

    public record RegionRequest(BigDecimal materialsCoef, BigDecimal worksCoef) {}
}
