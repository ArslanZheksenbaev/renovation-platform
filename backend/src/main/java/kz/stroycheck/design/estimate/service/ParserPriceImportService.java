package kz.stroycheck.design.estimate.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import kz.stroycheck.design.estimate.config.EstimateProperties;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ImportCategoryDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ImportResultDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ImportStatus;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.PriceDto;
import kz.stroycheck.design.estimate.entity.EstimateParserPrice;
import kz.stroycheck.design.estimate.entity.EstimatePriceImport;
import kz.stroycheck.design.estimate.repository.EstimateItemRepository;
import kz.stroycheck.design.estimate.repository.EstimateParserPriceRepository;
import kz.stroycheck.design.estimate.repository.EstimatePriceImportRepository;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Import of the parser results ({@code summary.json}, optionally {@code run_meta.json}) into the current prices
 * of the parser categories (TZ-10, p. 4.4). Unknown JSON fields are ignored.
 */
@Service
@RequiredArgsConstructor
public class ParserPriceImportService {

    /** The files are a few kilobytes; anything bigger is not a parser result. */
    static final int MAX_FILE_BYTES = 1_000_000;

    private static final BigDecimal MAX_PRICE = new BigDecimal("9999999999");
    private static final DateTimeFormatter GENERATED_RUN_ID =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private final EstimateParserPriceRepository priceRepository;
    private final EstimatePriceImportRepository importRepository;
    private final EstimateItemRepository itemRepository;
    private final EstimateProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /** What a run brings: validated prices by category and the run identity. */
    private record Pending(EstimateParserPrice old, EstimateParserPrice incoming, boolean changed) {}

    private record Run(
            String runId, String parserVersion, OffsetDateTime collectedAt, Map<String, EstimateParserPrice> prices) {}

    /**
     * Previews ({@code dryRun}) or applies a parser run.
     *
     * @param meta may be null
     * @param importedBy the admin; may be null
     * @throws BusinessException ESTIMATE_010 for a bad file (nothing is applied), ESTIMATE_012 for a repeated run
     */
    @Transactional
    public ImportResultDto importRun(byte[] summary, byte[] meta, boolean dryRun, UUID importedBy) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        JsonNode summaryJson = readJson(summary, "summary");
        JsonNode metaJson = meta == null || meta.length == 0 ? null : readJson(meta, "meta");
        Run run = parseRun(summaryJson, metaJson, now);
        if (importRepository.existsByRunId(run.runId())) {
            throw new BusinessException(ErrorCode.ESTIMATE_RUN_ALREADY_IMPORTED);
        }

        Set<String> known = Set.copyOf(itemRepository.findActiveParserCategories());
        Map<String, EstimateParserPrice> current = priceRepository.findAll().stream()
                .collect(Collectors.toMap(EstimateParserPrice::getParserCategory, p -> p));
        List<String> warnings = new ArrayList<>();
        List<ImportCategoryDto> categories = new ArrayList<>();
        List<Pending> pending = new ArrayList<>();

        for (EstimateParserPrice incoming : run.prices().values()) {
            String category = incoming.getParserCategory();
            EstimateParserPrice old = current.get(category);
            BigDecimal changePct = changePct(old, incoming);
            ImportStatus status;
            if (!known.contains(category)) {
                status = ImportStatus.UNKNOWN_CATEGORY;
                warnings.add("Категория «" + category + "» не привязана ни к одной позиции: цена не применена");
            } else if (incoming.getNSources() < properties.getParser().getMinSources()) {
                status = ImportStatus.SKIPPED_LOW_SOURCES;
                warnings.add("Категория «" + category + "»: магазинов " + incoming.getNSources() + ", нужно не меньше "
                        + properties.getParser().getMinSources() + ", прежняя цена осталась");
            } else if (old != null && incoming.getCollectedAt().isBefore(old.getCollectedAt())) {
                // an older run must not roll fresh prices back
                status = ImportStatus.SKIPPED_OLDER;
                warnings.add("Категория «" + category + "»: прогон старше текущих цен, прежняя цена осталась");
            } else {
                status = old != null && sameValues(old, incoming) ? ImportStatus.UNCHANGED : ImportStatus.APPLIED;
                if (changePct != null
                        && changePct.abs().compareTo(properties.getParser().getReviewChangePct()) > 0) {
                    warnings.add("Категория «" + category + "»: цена изменилась на " + changePct.toPlainString()
                            + "%, проверьте прогон");
                }
                pending.add(new Pending(old, incoming, status == ImportStatus.APPLIED));
            }
            categories.add(new ImportCategoryDto(category, toDto(old), toDto(incoming), changePct, status));
        }

        if (!dryRun) {
            // merging changes managed rows: it must not happen in a preview, the transaction would flush it
            priceRepository.saveAll(pending.stream()
                    .map(p -> merge(p.old(), p.incoming(), p.changed(), now))
                    .toList());
            importRepository.save(EstimatePriceImport.builder()
                    .runId(run.runId())
                    .parserVersion(run.parserVersion())
                    .collectedAt(run.collectedAt())
                    .importedAt(now)
                    .importedBy(importedBy)
                    .summary(summaryJson)
                    .meta(metaJson)
                    .build());
        }
        return new ImportResultDto(run.runId(), run.collectedAt(), !dryRun, categories, warnings);
    }

    // ── parsing ──────────────────────────────────────────────────────────────────────────

    private JsonNode readJson(byte[] bytes, String what) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_FILE_BYTES) {
            throw invalid("The " + what + " file is empty or too large");
        }
        try {
            JsonNode node = objectMapper.readTree(bytes);
            if (node == null || !node.isObject()) {
                throw invalid("The " + what + " file must be a JSON object");
            }
            return node;
        } catch (JsonProcessingException e) {
            throw invalid("The " + what + " file is not valid JSON");
        } catch (IOException e) {
            throw invalid("The " + what + " file cannot be read");
        }
    }

    private Run parseRun(JsonNode summary, JsonNode meta, OffsetDateTime now) {
        String runId;
        String parserVersion = null;
        OffsetDateTime collectedAt;
        if (meta == null) {
            runId = "manual-" + GENERATED_RUN_ID.format(now);
            collectedAt = now;
        } else {
            runId = text(meta, "run_id");
            if (runId == null || runId.isBlank() || runId.length() > 64) {
                throw invalid("run_id of the meta file is missing or longer than 64 characters");
            }
            String started = text(meta, "started_at");
            collectedAt = parseStartedAt(started);
            if (collectedAt.isAfter(now.plusDays(1))) {
                throw invalid("started_at of the meta file is in the future");
            }
            parserVersion = text(meta, "parser_version");
            if (parserVersion != null && parserVersion.length() > 20) {
                parserVersion = parserVersion.substring(0, 20);
            }
        }

        Map<String, String> errors = new LinkedHashMap<>();
        Map<String, EstimateParserPrice> prices = new LinkedHashMap<>();
        summary.fields().forEachRemaining(entry -> {
            String problem = null;
            try {
                prices.put(entry.getKey(), parsePrice(entry.getKey(), entry.getValue(), runId, collectedAt, now));
            } catch (IllegalArgumentException e) {
                problem = e.getMessage();
            }
            if (problem != null) {
                errors.put(entry.getKey(), problem);
            }
        });
        if (prices.isEmpty() && errors.isEmpty()) {
            throw invalid("The summary file has no categories");
        }
        if (!errors.isEmpty()) {
            String message = "Invalid price file: "
                    + errors.entrySet().stream()
                            .map(e -> e.getKey() + ": " + e.getValue())
                            .collect(Collectors.joining("; "));
            throw new BusinessException(ErrorCode.ESTIMATE_INVALID_IMPORT, message, errors);
        }
        return new Run(runId, parserVersion, collectedAt, prices);
    }

    private EstimateParserPrice parsePrice(
            String category, JsonNode node, String runId, OffsetDateTime collectedAt, OffsetDateTime now) {
        if (!node.isObject()) {
            throw new IllegalArgumentException("the value must be an object");
        }
        if (category.isBlank() || category.length() > 32) {
            throw new IllegalArgumentException("the category name is empty or longer than 32 characters");
        }
        BigDecimal median = price(node, "median");
        BigDecimal min = price(node, "min");
        BigDecimal max = price(node, "max");
        if (min.compareTo(median) > 0 || median.compareTo(max) > 0) {
            throw new IllegalArgumentException("min <= median <= max does not hold");
        }
        JsonNode sources = node.get("n_sources");
        if (sources == null || !sources.isIntegralNumber() || sources.asInt() < 1) {
            throw new IllegalArgumentException("n_sources must be an integer >= 1");
        }
        int products = 0;
        JsonNode productsNode = node.get("n_products");
        if (productsNode != null && !productsNode.isNull()) {
            if (!productsNode.isIntegralNumber() || productsNode.asInt() < 0) {
                throw new IllegalArgumentException("n_products must be an integer >= 0");
            }
            products = productsNode.asInt();
        }
        Map<String, BigDecimal> perSite = new LinkedHashMap<>();
        JsonNode sites = node.get("per_site_median");
        if (sites != null && !sites.isNull()) {
            if (!sites.isObject()) {
                throw new IllegalArgumentException("per_site_median must be an object");
            }
            sites.fields().forEachRemaining(site -> {
                if (!site.getValue().isNumber()
                        || site.getValue().decimalValue().signum() <= 0) {
                    throw new IllegalArgumentException("per_site_median of " + site.getKey() + " must be positive");
                }
                perSite.put(site.getKey(), site.getValue().decimalValue().setScale(2, RoundingMode.HALF_UP));
            });
        }
        return EstimateParserPrice.builder()
                .parserCategory(category)
                .median(median)
                .min(min)
                .max(max)
                .nSources(sources.asInt())
                .nProducts(products)
                .perSiteMedian(perSite)
                .runId(runId)
                .collectedAt(collectedAt)
                .updatedAt(now)
                .build();
    }

    private static BigDecimal price(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isNumber()) {
            throw new IllegalArgumentException(field + " must be a number");
        }
        BigDecimal result = value.decimalValue().setScale(2, RoundingMode.HALF_UP);
        if (result.signum() <= 0 || result.compareTo(MAX_PRICE) > 0) {
            throw new IllegalArgumentException(field + " must be positive and finite");
        }
        return result;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || !value.isTextual() ? null : value.asText();
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.ESTIMATE_INVALID_IMPORT, message);
    }

    // ── comparison and merge ─────────────────────────────────────────────────────────────

    private static boolean sameValues(EstimateParserPrice a, EstimateParserPrice b) {
        return a.getMedian().compareTo(b.getMedian()) == 0
                && a.getMin().compareTo(b.getMin()) == 0
                && a.getMax().compareTo(b.getMax()) == 0
                && a.getNSources() == b.getNSources()
                && a.getNProducts() == b.getNProducts();
    }

    private static BigDecimal changePct(EstimateParserPrice old, EstimateParserPrice incoming) {
        if (old == null || old.getMedian().signum() == 0) {
            return null;
        }
        return incoming.getMedian()
                .subtract(old.getMedian())
                .multiply(BigDecimal.valueOf(100))
                .divide(old.getMedian(), 1, RoundingMode.HALF_UP);
    }

    /** ISO date-time with an offset; without one (Python {@code isoformat()} of a naive time) it is read as UTC. */
    static OffsetDateTime parseStartedAt(String started) {
        if (started == null || started.isBlank()) {
            throw invalid("started_at of the meta file is missing or is not a date and time");
        }
        try {
            return OffsetDateTime.parse(started);
        } catch (DateTimeParseException e) {
            try {
                return java.time.LocalDateTime.parse(started).atOffset(ZoneOffset.UTC);
            } catch (DateTimeParseException e2) {
                throw invalid("started_at of the meta file is missing or is not a date and time");
            }
        }
    }

    /**
     * The row to store: a changed price moves {@code updatedAt} (it makes the saved estimates outdated); an
     * unchanged one only takes over the run and the date, so that it does not turn stale.
     */
    private static EstimateParserPrice merge(
            EstimateParserPrice old, EstimateParserPrice incoming, boolean changed, OffsetDateTime now) {
        if (old == null) {
            return incoming;
        }
        old.setMedian(incoming.getMedian());
        old.setMin(incoming.getMin());
        old.setMax(incoming.getMax());
        old.setNSources(incoming.getNSources());
        old.setNProducts(incoming.getNProducts());
        old.setPerSiteMedian(incoming.getPerSiteMedian());
        old.setRunId(incoming.getRunId());
        old.setCollectedAt(incoming.getCollectedAt());
        if (changed) {
            old.setUpdatedAt(now);
        }
        return old;
    }

    private static PriceDto toDto(EstimateParserPrice p) {
        return p == null
                ? null
                : new PriceDto(p.getMedian(), p.getMin(), p.getMax(), p.getNSources(), p.getNProducts());
    }
}
