package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.design.entity.DesignGenerationMaterial;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignMaterialSource;
import kz.stroycheck.design.entity.DesignPlan;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.provider.DesignLlmClient;
import kz.stroycheck.design.repository.DesignGenerationMaterialRepository;
import kz.stroycheck.design.repository.DesignGenerationRepository;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Estimate of a design end to end (TZ-10): the seed of V26, the customer API, the parser price import and
 * the snapshot semantics. No network: the design worker is off the path (generations are inserted as DONE).
 */
@AutoConfigureMockMvc
// The properties and the mock beans are the same as in DesignGenerationIT on purpose: one cached context, one
// design worker. A second context with the worker would take the Kafka messages of the first one (same group).
@TestPropertySource(
        properties = {
            "stroycheck.design.enabled=true",
            "stroycheck.design.provider-mode=stub",
            "stroycheck.design.stub.delay=300ms",
            "stroycheck.design.provider-retry-pauses=0s,0s"
        })
class DesignEstimateIT extends BaseIntegrationTest {

    @MockBean
    private DesignLlmClient llmClient;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private DesignGenerationRepository generationRepository;

    @Autowired
    private DesignGenerationMaterialRepository generationMaterialRepository;

    private User customer;
    private String customerToken;
    private String otherToken;
    private String adminToken;

    private User user(String email, String phone, UserRole role) {
        return userRepository.save(User.builder()
                .email(email)
                .passwordHash("hash")
                .phone(phone)
                .fullName(email)
                .role(role)
                .build());
    }

    @BeforeEach
    void setUp() {
        customer = user("estimate-customer@example.com", "+77003330001", UserRole.CUSTOMER);
        User other = user("estimate-other@example.com", "+77003330002", UserRole.CUSTOMER);
        User admin = user("estimate-admin@example.com", "+77003330003", UserRole.ADMIN);
        customerToken = "Bearer " + jwtService.generateAccessToken(customer.getId(), customer.getEmail(), "CUSTOMER");
        otherToken = "Bearer " + jwtService.generateAccessToken(other.getId(), other.getEmail(), "CUSTOMER");
        adminToken = "Bearer " + jwtService.generateAccessToken(admin.getId(), admin.getEmail(), "ADMIN");
    }

    /** The tests change the shared seed (prices, a manual price, a coefficient): put it back for the other tests. */
    @AfterEach
    void restoreSeed() {
        jdbcTemplate.update("DELETE FROM estimate_price_imports WHERE run_id <> '20261113T073409Z'");
        jdbcTemplate.update("UPDATE estimate_parser_prices SET median = 5330.01, min = 4390.00, max = 12020.02,"
                + " n_sources = 5, n_products = 101, run_id = '20261113T073409Z',"
                + " per_site_median = '{\"12kz\": 5330.01, \"akvilon\": 6850.0, \"kz-tnp\": 4390.0, \"megastroy\": 12020.02,"
                + " \"stroydecor\": 4915.0}'::jsonb,"
                + " collected_at = '2026-11-13T07:34:09Z', updated_at = '2026-11-13T07:34:09Z'"
                + " WHERE parser_category = 'laminate'");
        jdbcTemplate.update("UPDATE estimate_items SET manual_price = 600, updated_by = NULL,"
                + " updated_at = '2026-11-13T07:34:09Z' WHERE code = 'MAT_UNDERLAY'");
        jdbcTemplate.update(
                "UPDATE estimate_regions SET materials_coef = 1.00, works_coef = 1.00 WHERE city = 'Алматы'");
    }

    // ── helpers ──────────────────────────────────────────────────────────────────────

    private UUID generation(DesignGenerationStatus status) {
        UUID id = UUID.randomUUID();
        generationRepository.save(DesignGeneration.builder()
                .id(id)
                .userId(customer.getId())
                .status(status)
                .plan(DesignPlan.FREE)
                .quotaPeriodKey("2026-11")
                .styleCode("SCANDI")
                .roomType(DesignRoomType.LIVING)
                .roomLengthM(new BigDecimal("5.2"))
                .roomWidthM(new BigDecimal("3.8"))
                .roomHeightM(new BigDecimal("2.7"))
                .notInCatalog(List.of("мраморная столешница"))
                .resultKey(status == DesignGenerationStatus.DONE ? "design/" + id + "/result.jpg" : null)
                .createdAt(OffsetDateTime.now())
                .version(0L)
                .build());
        String[][] materials = {
            {"FLOOR", "FLOOR_LAMINATE_GREY"},
            {"WALLS", "WALLS_PAINT_WHITE"},
            {"CEILING", "CEILING_STRETCH_MATTE_WHITE"},
            {"BASEBOARD", "BASEBOARD_MDF_WHITE"},
            {"LIGHTING", "LIGHTING_PENDANT_MINIMAL"}
        };
        if (status == DesignGenerationStatus.DONE) {
            for (String[] m : materials) {
                generationMaterialRepository.save(DesignGenerationMaterial.builder()
                        .generationId(id)
                        .category(DesignMaterialCategory.valueOf(m[0]))
                        .materialCode(m[1])
                        .source(DesignMaterialSource.STYLE)
                        .build());
            }
        }
        return id;
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return objectMapper.readTree(actions.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private ResultActions getEstimate(String token, UUID id) throws Exception {
        return mockMvc.perform(
                get("/api/v1/design/generations/" + id + "/estimate").header("Authorization", token));
    }

    private ResultActions putEstimate(String token, UUID id, String json) throws Exception {
        var request = put("/api/v1/design/generations/" + id + "/estimate").header("Authorization", token);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }

    /** The lines of an answer in one comparable form: the JSON of PUT and of GET differ in the number scale only. */
    private static List<String> lines(JsonNode estimate) {
        List<String> result = new ArrayList<>();
        for (JsonNode category : estimate.at("/data/categories")) {
            for (JsonNode line : category.get("lines")) {
                result.add(category.get("category").asText() + "|"
                        + line.get("itemCode").asText() + "|"
                        + new BigDecimal(line.get("quantity").asText())
                                .stripTrailingZeros()
                                .toPlainString() + "|"
                        + line.get("unitPrice").asText() + "|"
                        + line.get("total").asText() + "|"
                        + line.get("priceSource").asText());
            }
        }
        return result;
    }

    private ResultActions importPrices(String summary, String meta, boolean dryRun) throws Exception {
        var request = multipart("/api/v1/admin/estimate/price-imports")
                .file(new MockMultipartFile(
                        "summary", "summary.json", "application/json", summary.getBytes(StandardCharsets.UTF_8)));
        if (meta != null) {
            request.file(new MockMultipartFile(
                    "meta", "run_meta.json", "application/json", meta.getBytes(StandardCharsets.UTF_8)));
        }
        request.param("dryRun", String.valueOf(dryRun)).header("Authorization", adminToken);
        return mockMvc.perform(request);
    }

    private static String summaryWithLaminate(String median) {
        return "{\"laminate\": {\"median\": " + median + ", \"min\": 7000, \"max\": 9500, \"n_sources\": 4,"
                + " \"n_products\": 40, \"per_site_median\": {\"a\": " + median + ", \"b\": 7000}}}";
    }

    private static String meta(String runId) {
        return "{\"run_id\": \"" + runId + "\", \"started_at\": \""
                + OffsetDateTime.now().toString() + "\", \"parser_version\": \"0.2.0\"}";
    }

    // ── customer flow ────────────────────────────────────────────────────────────────

    @Test
    void seedOfTheMigration_isThere() {
        assertEquals(74, jdbcTemplate.queryForObject("SELECT count(*) FROM estimate_items", Integer.class));
        assertEquals(13, jdbcTemplate.queryForObject("SELECT count(*) FROM estimate_regions", Integer.class));
        assertEquals(4, jdbcTemplate.queryForObject("SELECT count(*) FROM estimate_parser_prices", Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM estimate_price_imports", Integer.class));
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM design_materials WHERE qty_basis IS NULL", Integer.class));
    }

    @Test
    void getBeforePut_is404_thenPutCreates_andGetReturnsTheSame() throws Exception {
        UUID id = generation(DesignGenerationStatus.DONE);

        getEstimate(customerToken, id)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ESTIMATE_404"));

        JsonNode created = body(putEstimate(customerToken, id, null).andExpect(status().isOk()));
        JsonNode data = created.get("data");
        assertEquals(0, data.get("version").asInt());
        assertEquals("STANDARD", data.at("/params/tier").asText());
        assertEquals("NEW_BUILDING", data.at("/params/roomCondition").asText());
        assertEquals("Алматы", data.at("/params/city").asText());
        assertEquals(19.76, data.at("/room/floorAreaM2").asDouble(), 0.001);
        assertEquals(44.75, data.at("/room/wallAreaM2").asDouble(), 0.001);
        assertEquals(17.2, data.at("/room/baseboardLengthM").asDouble(), 0.001);
        assertEquals(
                List.of("FLOOR", "WALLS", "CEILING", "BASEBOARD", "LIGHTING"),
                java.util.stream.StreamSupport.stream(data.get("categories").spliterator(), false)
                        .map(c -> c.get("category").asText())
                        .toList());
        assertEquals("мраморная столешница", data.at("/notInCatalog/0").asText());
        assertTrue(data.at("/totals/grand").asLong() > 0);
        assertFalse(data.get("pricesOutdated").asBoolean());
        // the seeded prices make the laminate line of the TZ example
        JsonNode floor = data.at("/categories/0");
        assertEquals("FLOOR", floor.get("category").asText());
        JsonNode laminate = null;
        for (JsonNode line : floor.get("lines")) {
            if (line.get("itemCode").asText().equals("MAT_LAMINATE")) {
                laminate = line;
            }
        }
        assertNotNull(laminate);
        assertEquals("FLOOR_LAMINATE_GREY", laminate.get("designMaterialCode").asText());
        assertEquals("PARSER", laminate.get("priceSource").asText());
        assertEquals(21.34, laminate.get("quantity").asDouble(), 0.001);
        assertEquals(5330, laminate.get("unitPrice").asLong());
        assertEquals(113_742, laminate.get("total").asLong());
        assertEquals(5, laminate.at("/priceInfo/shops").asInt());
        assertEquals(101, laminate.at("/priceInfo/products").asInt());

        JsonNode fetched = body(getEstimate(customerToken, id).andExpect(status().isOk()));
        assertEquals(lines(created), lines(fetched));
        assertEquals(data.get("totals"), fetched.at("/data/totals"));
        assertEquals(data.get("id"), fetched.at("/data/id"));
        assertEquals(data.get("version"), fetched.at("/data/version"));
        assertEquals(data.get("params"), fetched.at("/data/params"));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM design_estimates", Integer.class));
    }

    @Test
    void options_listCitiesAndTheDateOfThePrices() throws Exception {
        mockMvc.perform(get("/api/v1/design/estimate/options").header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cities.length()").value(12))
                .andExpect(jsonPath("$.data.defaultCity").value("Алматы"))
                .andExpect(jsonPath("$.data.tiers.length()").value(3))
                .andExpect(jsonPath("$.data.roomConditions.length()").value(3))
                .andExpect(jsonPath("$.data.priceShops.length()").value(5))
                .andExpect(jsonPath("$.data.reservePct").value(10))
                .andExpect(jsonPath("$.data.accuracyPct").value(15));
    }

    @Test
    void putWithParameters_recalculatesAndReplacesTheLines() throws Exception {
        UUID id = generation(DesignGenerationStatus.DONE);
        JsonNode first = body(putEstimate(customerToken, id, null).andExpect(status().isOk()));

        JsonNode second = body(putEstimate(
                        customerToken,
                        id,
                        "{\"version\": 0, \"params\": {\"tier\": \"PREMIUM\", \"city\": \"Шымкент\","
                                + " \"roomCondition\": \"READY\", \"excludedCategories\": [\"LIGHTING\"],"
                                + " \"includeWorks\": false, \"includeReserve\": false}}")
                .andExpect(status().isOk()));

        assertEquals(1, second.at("/data/version").asInt());
        assertEquals("Шымкент", second.at("/data/params/city").asText());
        assertEquals(0, second.at("/data/totals/works").asLong());
        assertEquals(0, second.at("/data/totals/reserve").asLong());
        assertEquals(4, second.at("/data/categories").size(), "lighting is excluded: no lines, no preparation");
        JsonNode ceiling = second.at("/data/categories/2");
        assertEquals("CEILING", ceiling.get("category").asText());
        assertEquals(0, ceiling.get("lines").size(), "the stretch ceiling is only a work, the works are off");
        assertEquals(0, ceiling.get("worksTotal").asLong());
        assertTrue(lines(second).stream().noneMatch(l -> l.contains("|WORK_")));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM design_estimates", Integer.class));
        assertEquals(
                lines(second).size(),
                jdbcTemplate.queryForObject("SELECT count(*) FROM design_estimate_lines", Integer.class));
        assertNotEquals(lines(first), lines(second));
    }

    @Test
    void invalidParameters_andStaleVersion() throws Exception {
        UUID id = generation(DesignGenerationStatus.DONE);

        putEstimate(customerToken, id, "{\"params\": {\"city\": \"Нарния\"}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ESTIMATE_002"));
        putEstimate(customerToken, id, "{\"params\": {\"tier\": \"LUX\"}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ESTIMATE_002"));
        putEstimate(customerToken, id, "{\"params\": {\"doors\": 7}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ESTIMATE_002"));

        putEstimate(customerToken, id, null).andExpect(status().isOk());
        putEstimate(customerToken, id, "{\"version\": 5}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ESTIMATE_003"));
        putEstimate(customerToken, id, "{\"version\": 0}").andExpect(status().isOk());
    }

    @Test
    void generationInProgress_is409Estimate001() throws Exception {
        UUID id = generation(DesignGenerationStatus.PROCESSING);

        putEstimate(customerToken, id, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ESTIMATE_001"));
    }

    @Test
    void someoneElsesGeneration_is404Design404() throws Exception {
        UUID id = generation(DesignGenerationStatus.DONE);
        putEstimate(customerToken, id, null).andExpect(status().isOk());

        getEstimate(otherToken, id)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DESIGN_404"));
        putEstimate(otherToken, id, null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DESIGN_404"));
        getEstimate(adminToken, id).andExpect(status().isForbidden());
    }

    @Test
    void deletingTheGeneration_deletesTheEstimateWithItsLines() throws Exception {
        UUID id = generation(DesignGenerationStatus.DONE);
        putEstimate(customerToken, id, null).andExpect(status().isOk());
        assertTrue(jdbcTemplate.queryForObject("SELECT count(*) FROM design_estimate_lines", Integer.class) > 0);

        mockMvc.perform(delete("/api/v1/design/generations/" + id).header("Authorization", customerToken))
                .andExpect(status().isNoContent());

        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM design_estimates", Integer.class));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM design_estimate_lines", Integer.class));
    }

    // ── prices ───────────────────────────────────────────────────────────────────────

    @Test
    void newImport_doesNotChangeTheSavedEstimate_butItIsOutdated_andARecalculationUsesTheNewPrices() throws Exception {
        UUID id = generation(DesignGenerationStatus.DONE);
        JsonNode before = body(putEstimate(customerToken, id, null).andExpect(status().isOk()));
        Thread.sleep(50);

        importPrices(summaryWithLaminate("8000"), meta("IT-RUN-1"), false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.applied").value(true))
                .andExpect(jsonPath("$.data.categories[0].category").value("laminate"))
                .andExpect(jsonPath("$.data.categories[0].status").value("APPLIED"))
                .andExpect(jsonPath("$.data.categories[0].old.median").value(5330.01))
                .andExpect(jsonPath("$.data.categories[0].new.median").value(8000.0));

        JsonNode stale = body(getEstimate(customerToken, id).andExpect(status().isOk()));
        assertTrue(stale.at("/data/pricesOutdated").asBoolean());
        assertEquals(lines(before), lines(stale), "the snapshot is not touched");
        assertEquals(before.at("/data/totals"), stale.at("/data/totals"));

        JsonNode after = body(putEstimate(customerToken, id, null).andExpect(status().isOk()));
        assertFalse(after.at("/data/pricesOutdated").asBoolean());
        assertTrue(after.at("/data/totals/grand").asLong()
                > before.at("/data/totals/grand").asLong());
        assertTrue(lines(after).stream().anyMatch(l -> l.contains("|MAT_LAMINATE|") && l.contains("|8000|")));
        assertEquals(1, after.at("/data/version").asInt());
    }

    @Test
    void manualPriceChange_makesTheEstimateOutdated() throws Exception {
        UUID id = generation(DesignGenerationStatus.DONE);
        putEstimate(customerToken, id, null).andExpect(status().isOk());
        Thread.sleep(50);

        mockMvc.perform(patch("/api/v1/admin/estimate/items/MAT_UNDERLAY")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"manualPrice\": 900}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.manualPrice").value(900))
                .andExpect(jsonPath("$.data.effectiveSource").value("MANUAL"));

        assertTrue(
                body(getEstimate(customerToken, id)).at("/data/pricesOutdated").asBoolean());
        UUID updatedBy = jdbcTemplate.queryForObject(
                "SELECT updated_by FROM estimate_items WHERE code = 'MAT_UNDERLAY'", UUID.class);
        assertNotNull(updatedBy);
    }

    @Test
    void import_dryRunWritesNothing_repeatedRunIs409_badFileIs400() throws Exception {
        importPrices(summaryWithLaminate("8000"), meta("IT-RUN-2"), true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.applied").value(false))
                .andExpect(jsonPath("$.data.categories[0].changePct").value(50.1));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM estimate_price_imports", Integer.class));
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM estimate_parser_prices WHERE run_id = 'IT-RUN-2'", Integer.class));

        importPrices(summaryWithLaminate("8000"), meta("IT-RUN-2"), false).andExpect(status().isOk());
        importPrices(summaryWithLaminate("8000"), meta("IT-RUN-2"), false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ESTIMATE_012"));
        importPrices(
                        "{\"laminate\": {\"median\": 5000, \"min\": 6000, \"max\": 7000, \"n_sources\": 3}}",
                        meta("IT-RUN-3"),
                        false)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ESTIMATE_010"));
        assertEquals(2, jdbcTemplate.queryForObject("SELECT count(*) FROM estimate_price_imports", Integer.class));
    }

    @Test
    void adminEndpoints_areForAdminsOnly_andListTheSeed() throws Exception {
        mockMvc.perform(get("/api/v1/admin/estimate/items").header("Authorization", customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/estimate/regions").header("Authorization", customerToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/admin/estimate/items?kind=WORK&q=ламината").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.data[0].kind").value("WORK"));
        mockMvc.perform(get("/api/v1/admin/estimate/parser-prices").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[0].category").value("laminate"))
                .andExpect(jsonPath("$.data[0].perSiteMedian.akvilon").value(6850.0));
        mockMvc.perform(get("/api/v1/admin/estimate/price-imports").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].runId").value("20261113T073409Z"))
                .andExpect(jsonPath("$.data[0].parserVersion").value("0.2.0"));
        mockMvc.perform(get("/api/v1/admin/estimate/regions").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(13))
                .andExpect(jsonPath("$.data[12].city").value("*"));
        mockMvc.perform(put("/api/v1/admin/estimate/regions/Алматы")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"materialsCoef\": 1.1, \"worksCoef\": 0.9}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.materialsCoef").value(1.1));
        mockMvc.perform(put("/api/v1/admin/estimate/regions/Алматы")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"materialsCoef\": 3, \"worksCoef\": 1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ESTIMATE_010"));
    }
}
