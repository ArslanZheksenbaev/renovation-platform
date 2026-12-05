package kz.stroycheck.design.estimate.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.design.DesignTestSupport;
import kz.stroycheck.design.estimate.config.EstimateProperties;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ImportCategoryDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ImportResultDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ImportStatus;
import kz.stroycheck.design.estimate.entity.EstimateParserPrice;
import kz.stroycheck.design.estimate.entity.EstimatePriceImport;
import kz.stroycheck.design.estimate.repository.EstimateItemRepository;
import kz.stroycheck.design.estimate.repository.EstimateParserPriceRepository;
import kz.stroycheck.design.estimate.repository.EstimatePriceImportRepository;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ClassPathResource;

@ExtendWith(MockitoExtension.class)
class ParserPriceImportServiceTest {

    private static final String NOW = "2026-11-28T10:00:00Z";

    @Mock
    private EstimateParserPriceRepository priceRepository;

    @Mock
    private EstimatePriceImportRepository importRepository;

    @Mock
    private EstimateItemRepository itemRepository;

    private ParserPriceImportService service;
    private final UUID admin = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        Clock clock = DesignTestSupport.clockAt(NOW);
        service = new ParserPriceImportService(
                priceRepository, importRepository, itemRepository, new EstimateProperties(), new ObjectMapper(), clock);
    }

    private void knownCategories(String... categories) {
        when(itemRepository.findActiveParserCategories()).thenReturn(List.of(categories));
    }

    private static byte[] fixture(String name) throws IOException {
        return new ClassPathResource("estimate/" + name).getInputStream().readAllBytes();
    }

    private static byte[] json(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String category(String median, String min, String max, int sources, int products) {
        return "{\"median\": %s, \"min\": %s, \"max\": %s, \"n_sources\": %d, \"n_products\": %d, \"per_site_median\": {\"a\": %s}}"
                .formatted(median, min, max, sources, products, median);
    }

    private static EstimateParserPrice existing(String category, String median, String min, String max) {
        OffsetDateTime old = OffsetDateTime.parse("2026-10-01T00:00:00Z");
        return EstimateParserPrice.builder()
                .parserCategory(category)
                .median(new BigDecimal(median))
                .min(new BigDecimal(min))
                .max(new BigDecimal(max))
                .nSources(3)
                .nProducts(10)
                .perSiteMedian(Map.of())
                .runId("old-run")
                .collectedAt(old)
                .updatedAt(old)
                .build();
    }

    private static ImportCategoryDto find(ImportResultDto result, String category) {
        return result.categories().stream()
                .filter(c -> c.category().equals(category))
                .findFirst()
                .orElseThrow();
    }

    private static void assertInvalid(ErrorCode code, Runnable action) {
        BusinessException e = assertThrows(BusinessException.class, action::run);
        assertEquals(code, e.getErrorCode());
    }

    @Test
    void realSummaryOfTheParser_isImported() throws IOException {
        knownCategories("laminate", "paint", "porcelain_tile", "wallpaper");

        ImportResultDto result = service.importRun(fixture("summary.json"), fixture("run_meta.json"), false, admin);

        assertEquals("20261113T073409Z", result.runId());
        assertEquals(
                OffsetDateTime.parse("2026-11-13T07:34:09Z").toInstant(),
                result.collectedAt().toInstant());
        assertTrue(result.applied());
        assertEquals(4, result.categories().size());
        assertTrue(result.categories().stream().allMatch(c -> c.status() == ImportStatus.APPLIED));
        assertTrue(result.warnings().isEmpty());
        ImportCategoryDto laminate = find(result, "laminate");
        assertNull(laminate.oldPrice());
        assertEquals(new BigDecimal("5330.01"), laminate.newPrice().median());
        assertEquals(new BigDecimal("12020.02"), laminate.newPrice().max());
        assertEquals(5, laminate.newPrice().nSources());
        assertEquals(new BigDecimal("2318.06"), find(result, "paint").newPrice().max(), "2318.0550000000003");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<EstimateParserPrice>> saved = ArgumentCaptor.forClass(List.class);
        verify(priceRepository).saveAll(saved.capture());
        assertEquals(4, saved.getValue().size());
        EstimateParserPrice stored = saved.getValue().stream()
                .filter(p -> p.getParserCategory().equals("laminate"))
                .findFirst()
                .orElseThrow();
        assertEquals(new BigDecimal("4390.00"), stored.getMin());
        assertEquals(101, stored.getNProducts());
        assertEquals(5, stored.getPerSiteMedian().size());
        assertEquals(new BigDecimal("6850.00"), stored.getPerSiteMedian().get("akvilon"));
        assertEquals("20261113T073409Z", stored.getRunId());
        assertEquals(OffsetDateTime.parse(NOW), stored.getUpdatedAt());

        ArgumentCaptor<EstimatePriceImport> history = ArgumentCaptor.forClass(EstimatePriceImport.class);
        verify(importRepository).save(history.capture());
        assertEquals("20261113T073409Z", history.getValue().getRunId());
        assertEquals("0.2.0", history.getValue().getParserVersion());
        assertEquals(admin, history.getValue().getImportedBy());
        assertTrue(history.getValue().getSummary().has("wallpaper"));
        assertEquals("0.2.0", history.getValue().getMeta().get("parser_version").asText());
    }

    @Test
    void dryRun_writesNothing_andDoesNotTouchTheCurrentPrices() throws IOException {
        knownCategories("laminate", "paint", "porcelain_tile", "wallpaper");
        EstimateParserPrice current = existing("laminate", "4000.00", "3000.00", "9000.00");
        when(priceRepository.findAll()).thenReturn(List.of(current));

        ImportResultDto result = service.importRun(fixture("summary.json"), fixture("run_meta.json"), true, admin);

        assertFalse(result.applied());
        assertEquals(ImportStatus.APPLIED, find(result, "laminate").status());
        assertEquals(
                new BigDecimal("4000.00"), find(result, "laminate").oldPrice().median());
        verify(priceRepository, never()).saveAll(any());
        verify(priceRepository, never()).save(any());
        verify(importRepository, never()).save(any());
        assertEquals(new BigDecimal("4000.00"), current.getMedian(), "a managed row must stay as it was");
        assertEquals("old-run", current.getRunId());
    }

    @Test
    void minAboveMedian_isRejected_andNothingIsApplied() {
        byte[] summary = json("{\"laminate\": " + category("5000", "6000", "7000", 5, 10) + ", \"paint\": "
                + category("1500", "1400", "1600", 3, 10) + "}");

        BusinessException e =
                assertThrows(BusinessException.class, () -> service.importRun(summary, null, false, admin));

        assertEquals(ErrorCode.ESTIMATE_INVALID_IMPORT, e.getErrorCode());
        assertEquals(Map.of("laminate", "min <= median <= max does not hold"), e.getDetails());
        verify(priceRepository, never()).saveAll(any());
        verify(importRepository, never()).save(any());
    }

    @Test
    void invalidFiles_areRejected() {
        assertInvalid(ErrorCode.ESTIMATE_INVALID_IMPORT, () -> service.importRun(json("not json"), null, true, admin));
        assertInvalid(ErrorCode.ESTIMATE_INVALID_IMPORT, () -> service.importRun(json("[]"), null, true, admin));
        assertInvalid(ErrorCode.ESTIMATE_INVALID_IMPORT, () -> service.importRun(json("{}"), null, true, admin));
        assertInvalid(ErrorCode.ESTIMATE_INVALID_IMPORT, () -> service.importRun(new byte[0], null, true, admin));
        // not positive, not a number, no sources
        assertInvalid(
                ErrorCode.ESTIMATE_INVALID_IMPORT,
                () -> service.importRun(json("{\"a\": " + category("0", "0", "0", 3, 1) + "}"), null, true, admin));
        assertInvalid(
                ErrorCode.ESTIMATE_INVALID_IMPORT,
                () -> service.importRun(json("{\"a\": " + category("\"5\"", "1", "9", 3, 1) + "}"), null, true, admin));
        assertInvalid(
                ErrorCode.ESTIMATE_INVALID_IMPORT,
                () -> service.importRun(json("{\"a\": " + category("5", "1", "9", 0, 1) + "}"), null, true, admin));
        // a broken meta
        byte[] ok = json("{\"a\": " + category("5", "1", "9", 3, 1) + "}");
        assertInvalid(ErrorCode.ESTIMATE_INVALID_IMPORT, () -> service.importRun(ok, json("{}"), true, admin));
        assertInvalid(
                ErrorCode.ESTIMATE_INVALID_IMPORT,
                () -> service.importRun(ok, json("{\"run_id\": \"r\", \"started_at\": \"yesterday\"}"), true, admin));
    }

    @Test
    void singleSource_isSkipped_andKeepsThePreviousPrice() {
        knownCategories("laminate", "paint");
        byte[] summary = json("{\"laminate\": " + category("5000", "4000", "6000", 1, 10) + ", \"paint\": "
                + category("1500", "1400", "1600", 3, 10) + "}");

        ImportResultDto result = service.importRun(summary, null, false, admin);

        assertEquals(ImportStatus.SKIPPED_LOW_SOURCES, find(result, "laminate").status());
        assertEquals(ImportStatus.APPLIED, find(result, "paint").status());
        assertEquals(1, result.warnings().size());
        assertTrue(result.warnings().get(0).contains("laminate"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<EstimateParserPrice>> saved = ArgumentCaptor.forClass(List.class);
        verify(priceRepository).saveAll(saved.capture());
        assertEquals(
                List.of("paint"),
                saved.getValue().stream()
                        .map(EstimateParserPrice::getParserCategory)
                        .toList());
    }

    @Test
    void unknownCategory_isReportedWithAWarning_andNotApplied() {
        knownCategories("laminate");
        byte[] summary = json("{\"laminate\": " + category("5000", "4000", "6000", 3, 10) + ", \"parquet\": "
                + category("9000", "8000", "9500", 3, 10) + "}");

        ImportResultDto result = service.importRun(summary, null, false, admin);

        assertEquals(ImportStatus.UNKNOWN_CATEGORY, find(result, "parquet").status());
        assertEquals(1, result.warnings().size());
        assertTrue(result.warnings().get(0).contains("parquet"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<EstimateParserPrice>> saved = ArgumentCaptor.forClass(List.class);
        verify(priceRepository).saveAll(saved.capture());
        assertEquals(1, saved.getValue().size());
        // the whole run is kept in the history, with the unknown category
        ArgumentCaptor<EstimatePriceImport> history = ArgumentCaptor.forClass(EstimatePriceImport.class);
        verify(importRepository).save(history.capture());
        assertTrue(history.getValue().getSummary().has("parquet"));
    }

    @Test
    void repeatedRunId_isAConflict() throws IOException {
        when(importRepository.existsByRunId("20261113T073409Z")).thenReturn(true);
        byte[] summary = fixture("summary.json");
        byte[] meta = fixture("run_meta.json");

        assertInvalid(ErrorCode.ESTIMATE_RUN_ALREADY_IMPORTED, () -> service.importRun(summary, meta, false, admin));
        verify(priceRepository, never()).saveAll(any());
    }

    @Test
    void withoutMeta_collectedAtIsNow_andTheRunIdIsGenerated() {
        knownCategories("laminate");
        byte[] summary = json("{\"laminate\": " + category("5000", "4000", "6000", 3, 10) + "}");

        ImportResultDto result = service.importRun(summary, null, false, admin);

        assertEquals(OffsetDateTime.parse(NOW).toInstant(), result.collectedAt().toInstant());
        assertEquals("manual-20261128T100000Z", result.runId());
        ArgumentCaptor<EstimatePriceImport> history = ArgumentCaptor.forClass(EstimatePriceImport.class);
        verify(importRepository).save(history.capture());
        assertNull(history.getValue().getMeta());
        assertNull(history.getValue().getParserVersion());
    }

    @Test
    void olderRun_isSkipped_andDoesNotRollTheFreshPriceBack() {
        knownCategories("laminate");
        EstimateParserPrice current = existing("laminate", "5000.00", "4000.00", "6000.00");
        when(priceRepository.findAll()).thenReturn(List.of(current));
        byte[] summary = json("{\"laminate\": " + category("3000", "2000", "4000", 3, 10) + "}");
        byte[] meta = json("{\"run_id\": \"older\", \"started_at\": \"2026-09-01T00:00:00+00:00\"}");

        ImportResultDto result = service.importRun(summary, meta, false, admin);

        assertEquals(ImportStatus.SKIPPED_OLDER, find(result, "laminate").status());
        assertEquals(new BigDecimal("5000.00"), current.getMedian());
        assertEquals("old-run", current.getRunId());
        assertTrue(result.warnings().get(0).contains("laminate"));
    }

    @Test
    void startedAtWithoutOffset_isReadAsUtc() {
        assertEquals(
                OffsetDateTime.parse("2026-11-13T07:34:09Z").toInstant(),
                ParserPriceImportService.parseStartedAt("2026-11-13T07:34:09").toInstant());
    }

    @Test
    void startedAtInTheFuture_isRejected() {
        byte[] summary = json("{\"laminate\": " + category("5000", "4000", "6000", 3, 10) + "}");
        byte[] meta = json("{\"run_id\": \"future\", \"started_at\": \"2027-01-01T00:00:00Z\"}");

        assertInvalid(ErrorCode.ESTIMATE_INVALID_IMPORT, () -> service.importRun(summary, meta, true, admin));
    }

    @Test
    void sameValues_areUnchanged_priceMovesNoUpdatedAt_butTakesTheNewRun() {
        knownCategories("laminate");
        EstimateParserPrice current = existing("laminate", "5000.00", "4000.00", "6000.00");
        current.setNSources(3);
        current.setNProducts(10);
        OffsetDateTime updatedBefore = current.getUpdatedAt();
        when(priceRepository.findAll()).thenReturn(List.of(current));
        byte[] summary = json("{\"laminate\": " + category("5000", "4000", "6000", 3, 10) + "}");

        ImportResultDto result = service.importRun(summary, null, false, admin);

        ImportCategoryDto laminate = find(result, "laminate");
        assertEquals(ImportStatus.UNCHANGED, laminate.status());
        assertEquals(0, laminate.changePct().signum());
        assertEquals(updatedBefore, current.getUpdatedAt(), "the saved estimates must not become outdated");
        assertEquals("manual-20261128T100000Z", current.getRunId());
        assertEquals(
                OffsetDateTime.parse(NOW).toInstant(), current.getCollectedAt().toInstant());
    }

    @Test
    void changedPrice_movesUpdatedAt_andBigChangeIsAWarning() {
        knownCategories("laminate", "paint");
        EstimateParserPrice laminate = existing("laminate", "5000.00", "4000.00", "6000.00");
        EstimateParserPrice paint = existing("paint", "1500.00", "1400.00", "1600.00");
        when(priceRepository.findAll()).thenReturn(List.of(laminate, paint));
        byte[] summary = json("{\"laminate\": " + category("7500", "4000", "9000", 3, 10) + ", \"paint\": "
                + category("1560", "1400", "1700", 3, 10) + "}");

        ImportResultDto result = service.importRun(summary, null, false, admin);

        assertEquals(new BigDecimal("50.0"), find(result, "laminate").changePct());
        assertEquals(new BigDecimal("4.0"), find(result, "paint").changePct());
        assertEquals(1, result.warnings().size(), "only the 50% change");
        assertTrue(result.warnings().get(0).contains("laminate"));
        assertEquals(new BigDecimal("7500.00"), laminate.getMedian());
        assertEquals(OffsetDateTime.parse(NOW), laminate.getUpdatedAt());
    }
}
