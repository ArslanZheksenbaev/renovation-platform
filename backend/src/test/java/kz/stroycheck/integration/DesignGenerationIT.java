package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.imageio.ImageIO;
import kz.stroycheck.design.entity.DesignPlan;
import kz.stroycheck.design.provider.DesignLlmClient;
import kz.stroycheck.design.service.DesignPlanService;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.JwtService;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Design generation end to end (TZ-9): multipart create, the Kafka worker with the stub provider, limits, PRO
 * issued by an admin, idempotency, privacy and deletion. MinIO is a mock; the LLM client is a mock: nothing
 * goes to the network.
 */
@AutoConfigureMockMvc
@TestPropertySource(
        properties = {
            "stroycheck.design.enabled=true",
            "stroycheck.design.provider-mode=stub",
            "stroycheck.design.stub.delay=300ms",
            "stroycheck.design.provider-retry-pauses=0s,0s"
        })
class DesignGenerationIT extends BaseIntegrationTest {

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
    private DesignPlanService planService;

    private User customer;
    private User other;
    private User admin;
    private String customerToken;
    private String otherToken;
    private String adminToken;
    private byte[] jpeg;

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
    void setUp() throws Exception {
        customer = user("design-customer@example.com", "+77002220001", UserRole.CUSTOMER);
        other = user("design-other@example.com", "+77002220002", UserRole.CUSTOMER);
        admin = user("design-admin@example.com", "+77002220003", UserRole.ADMIN);
        customerToken = "Bearer " + jwtService.generateAccessToken(customer.getId(), customer.getEmail(), "CUSTOMER");
        otherToken = "Bearer " + jwtService.generateAccessToken(other.getId(), other.getEmail(), "CUSTOMER");
        adminToken = "Bearer " + jwtService.generateAccessToken(admin.getId(), admin.getEmail(), "ADMIN");

        BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(Color.ORANGE);
        g.fillRect(0, 0, 800, 600);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", out);
        jpeg = out.toByteArray();

        // MinIO is a mock: the worker reads the source back through it
        when(storageService.downloadBytes(anyString(), anyString())).thenReturn(jpeg);
        when(storageService.getPresignedUrl(anyString(), anyString()))
                .thenAnswer(i -> "http://signed/" + i.getArgument(1));
    }

    /**
     * A generation that is still running when the test ends would be processed after the mocks are reset and the
     * tables are truncated: wait until the worker is idle. Runs before the base class cleanup.
     */
    @org.junit.jupiter.api.AfterEach
    void awaitWorkerIdle() throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            Integer active = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM design_generations WHERE status IN ('QUEUED', 'PROCESSING')", Integer.class);
            if (active == null || active == 0) {
                return;
            }
            Thread.sleep(200);
        }
    }

    // ── helpers ──────────────────────────────────────────────────────────────────────

    private MockHttpServletRequestBuilder createRequest(String token, String idempotencyKey) {
        return createRequest(token, idempotencyKey, Map.of());
    }

    /** The form with valid defaults; {@code overrides} replace a parameter instead of adding a second value. */
    private MockHttpServletRequestBuilder createRequest(
            String token, String idempotencyKey, Map<String, String> overrides) {
        Map<String, String> form = new java.util.LinkedHashMap<>();
        form.put("roomType", "LIVING");
        form.put("styleCode", "SCANDI");
        form.put("lengthM", "5.2");
        form.put("widthM", "3.8");
        form.put("heightM", "2.7");
        form.putAll(overrides);
        MockHttpServletRequestBuilder request = multipart("/api/v1/design/generations")
                .file(new MockMultipartFile("photo", "room.jpg", "image/jpeg", jpeg))
                .header("Authorization", token);
        form.forEach(request::param);
        request.header(
                "Idempotency-Key",
                idempotencyKey != null ? idempotencyKey : UUID.randomUUID().toString());
        return request;
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return objectMapper.readTree(
                actions.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    private String createOk(String token) throws Exception {
        return body(mockMvc.perform(createRequest(token, null)).andExpect(status().isAccepted()))
                .at("/data/id")
                .asText();
    }

    private JsonNode getGeneration(String token, String id) throws Exception {
        return body(mockMvc.perform(get("/api/v1/design/generations/" + id).header("Authorization", token))
                .andExpect(status().isOk()));
    }

    private JsonNode awaitFinal(String token, String id) throws Exception {
        for (int i = 0; i < 150; i++) {
            JsonNode generation = getGeneration(token, id);
            String state = generation.at("/data/status").asText();
            if (state.equals("DONE") || state.equals("FAILED")) {
                return generation;
            }
            Thread.sleep(200);
        }
        fail("the generation " + id + " did not finish in 30 seconds");
        return null;
    }

    private JsonNode quota(String token) throws Exception {
        return body(mockMvc.perform(get("/api/v1/design/quota").header("Authorization", token))
                .andExpect(status().isOk()));
    }

    private int usedInDatabase(User user) {
        List<Integer> used = jdbcTemplate.queryForList(
                "SELECT used FROM design_quota_usage WHERE user_id = ?", Integer.class, user.getId());
        return used.isEmpty() ? 0 : used.get(0);
    }

    // ── flow ─────────────────────────────────────────────────────────────────────────

    @Test
    void create_runsThroughTheWorker_toDone_withMaterialsAndNotification() throws Exception {
        String id = createOk(customerToken);

        JsonNode done = awaitFinal(customerToken, id);

        assertEquals("DONE", done.at("/data/status").asText());
        assertEquals("FREE", done.at("/data/plan").asText());
        assertEquals("SCANDI", done.at("/data/style/code").asText());
        assertEquals(5, done.at("/data/materials").size(), "one material per category");
        assertEquals("FLOOR", done.at("/data/materials/0/category").asText());
        assertEquals("STYLE", done.at("/data/materials/0/source").asText());
        assertTrue(done.at("/data/resultUrl").asText().startsWith("http://signed/"));
        assertTrue(done.at("/data/sourceUrl").asText().startsWith("http://signed/"));
        assertEquals(5.2, done.at("/data/room/lengthM").asDouble(), 0.001);
        assertTrue(done.at("/data/finalPrompt").isMissingNode(), "final_prompt is never returned");

        assertEquals(
                "stub",
                jdbcTemplate.queryForObject(
                        "SELECT provider FROM design_generations WHERE id = ?::uuid", String.class, id));
        assertTrue(jdbcTemplate
                .queryForObject("SELECT final_prompt FROM design_generations WHERE id = ?::uuid", String.class, id)
                .contains("Redesign the living room"));
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM notifications WHERE user_id = ? AND type = 'DESIGN' AND link = ?",
                        Integer.class,
                        customer.getId(),
                        "/design/" + id));

        JsonNode quota = quota(customerToken);
        assertEquals("FREE", quota.at("/data/plan").asText());
        assertEquals(3, quota.at("/data/limit").asInt());
        assertEquals(1, quota.at("/data/used").asInt());
        assertEquals(2, quota.at("/data/remaining").asInt());
        assertEquals(0, quota.at("/data/activeGenerations").asInt());

        mockMvc.perform(get("/api/v1/design/generations").header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value(id))
                .andExpect(jsonPath("$.data.items[0].styleName").value("Скандинавский"))
                .andExpect(jsonPath("$.data.total").value(1));
    }

    @Test
    void styles_areAvailableToAnyAuthenticatedUser() throws Exception {
        mockMvc.perform(get("/api/v1/design/styles").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(6))
                .andExpect(jsonPath("$.data[0].materials.length()").value(5));
        mockMvc.perform(get("/api/v1/design/styles")).andExpect(status().isUnauthorized());
    }

    @Test
    void wishes_replaceMaterialsFromTheCatalog_andTheRestIsReported() throws Exception {
        when(llmClient.complete(any(), any(), any()))
                .thenReturn(
                        new DesignLlmClient.LlmResponse(
                                false,
                                """
                        {"rejected": false, "rejectReason": "",
                         "replacements": [{"category": "FLOOR", "materialCode": "FLOOR_PORCELAIN_BLACK"}],
                         "notInCatalog": ["мраморная столешница"],
                         "imagePromptEn": "add a large green sofa"}"""));

        String id = body(mockMvc.perform(
                                createRequest(customerToken, null, Map.of("prompt", "чёрный пол и зелёный диван")))
                        .andExpect(status().isAccepted()))
                .at("/data/id")
                .asText();
        JsonNode done = awaitFinal(customerToken, id);

        assertEquals("DONE", done.at("/data/status").asText());
        assertEquals("FLOOR_PORCELAIN_BLACK", done.at("/data/materials/0/code").asText());
        assertEquals("PROMPT", done.at("/data/materials/0/source").asText());
        assertEquals("STYLE", done.at("/data/materials/1/source").asText());
        assertEquals("мраморная столешница", done.at("/data/notInCatalog/0").asText());
        assertEquals("чёрный пол и зелёный диван", done.at("/data/prompt").asText());
        assertTrue(jdbcTemplate
                .queryForObject("SELECT final_prompt FROM design_generations WHERE id = ?::uuid", String.class, id)
                .contains("add a large green sofa"));
    }

    @Test
    void rejectedWishes_failTheGeneration_andGiveTheAttemptBack() throws Exception {
        when(llmClient.complete(any(), any(), any()))
                .thenReturn(new DesignLlmClient.LlmResponse(
                        false,
                        "{\"rejected\": true, \"rejectReason\": \"не про интерьер\", \"replacements\": [],"
                                + " \"notInCatalog\": [], \"imagePromptEn\": \"\"}"));

        String id = body(mockMvc.perform(createRequest(customerToken, null, Map.of("prompt", "напиши стихи")))
                        .andExpect(status().isAccepted()))
                .at("/data/id")
                .asText();
        JsonNode failed = awaitFinal(customerToken, id);

        assertEquals("FAILED", failed.at("/data/status").asText());
        assertEquals("PROMPT_REJECTED", failed.at("/data/errorCode").asText());
        assertFalse(failed.at("/data/errorMessage").asText().isBlank());
        assertEquals(0, usedInDatabase(customer), "the quota is refunded");
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM notifications WHERE user_id = ? AND type = 'DESIGN' AND title LIKE 'Не удалось%'",
                        Integer.class, customer.getId()));
    }

    // ── limits ───────────────────────────────────────────────────────────────────────

    @Test
    void fourthFreeGeneration_isPaymentRequired_thenAdminGrantsPro_with50() throws Exception {
        for (int i = 0; i < 3; i++) {
            awaitFinal(customerToken, createOk(customerToken));
        }

        mockMvc.perform(createRequest(customerToken, null))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("DESIGN_002"))
                .andExpect(jsonPath("$.details.plan").value("FREE"))
                .andExpect(jsonPath("$.details.limit").value("3"))
                .andExpect(jsonPath("$.details.periodEndsAt").exists());
        assertEquals(3, usedInDatabase(customer));

        // the admin issues PRO
        mockMvc.perform(post("/api/v1/admin/design/subscriptions")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                "{\"email\": \"design-customer@example.com\", \"days\": 30, \"comment\": \"Kaspi 1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.plan").value("PRO"))
                .andExpect(jsonPath("$.data.active").value(true));

        JsonNode quota = quota(customerToken);
        assertEquals("PRO", quota.at("/data/plan").asText());
        assertEquals(50, quota.at("/data/limit").asInt());
        assertEquals(0, quota.at("/data/used").asInt(), "PRO has its own period");
        assertEquals(2, quota.at("/data/maxActiveGenerations").asInt());
        assertFalse(quota.at("/data/subscriptionEndsAt").isMissingNode());

        String id = createOk(customerToken);
        JsonNode done = awaitFinal(customerToken, id);
        assertEquals("PRO", done.at("/data/plan").asText());
    }

    @Test
    void revokedPro_isFreeAgain() throws Exception {
        JsonNode grant = body(mockMvc.perform(post("/api/v1/admin/design/subscriptions")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"design-customer@example.com\", \"days\": 30}"))
                .andExpect(status().isCreated()));
        String subscriptionId = grant.at("/data/id").asText();
        assertEquals("PRO", quota(customerToken).at("/data/plan").asText());

        mockMvc.perform(post("/api/v1/admin/design/subscriptions/" + subscriptionId + "/revoke")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\": \"error\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        assertEquals("FREE", quota(customerToken).at("/data/plan").asText());
        mockMvc.perform(get("/api/v1/admin/design/subscriptions")
                        .param("email", "design-customer@example.com")
                        .header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void renewal_startsWhenTheCurrentSubscriptionEnds() throws Exception {
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/admin/design/subscriptions")
                            .header("Authorization", adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\": \"design-customer@example.com\", \"days\": 30}"))
                    .andExpect(status().isCreated());
        }

        JsonNode list = body(mockMvc.perform(get("/api/v1/admin/design/subscriptions")
                        .param("email", "design-customer@example.com")
                        .header("Authorization", adminToken))
                .andExpect(status().isOk()));
        assertEquals(2, list.at("/data").size());
        // newest first: the second subscription starts exactly where the first one ends
        assertEquals(
                list.at("/data/1/endsAt").asText(), list.at("/data/0/startsAt").asText());
    }

    @Test
    void grantingToANonCustomer_isDesign007_andOnlyAdminsMayGrant() throws Exception {
        mockMvc.perform(post("/api/v1/admin/design/subscriptions")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"design-admin@example.com\", \"days\": 30}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DESIGN_007"));
        mockMvc.perform(post("/api/v1/admin/design/subscriptions")
                        .header("Authorization", customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"design-customer@example.com\", \"days\": 30}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void secondRequestWhileOneIsInProgress_isConflict_andDoesNotChargeTheQuota() throws Exception {
        String first = createOk(customerToken); // the stub takes 300 ms: the first one is still active

        mockMvc.perform(createRequest(customerToken, null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DESIGN_005"));

        awaitFinal(customerToken, first);
        assertEquals(1, usedInDatabase(customer), "the refused request was not charged");
    }

    @Test
    void parallelCharges_atTheRemainingOfTwo_giveExactlyTwoSuccesses() throws Exception {
        DesignPlanService.PlanInfo plan = planService.currentPlan(customer.getId());
        assertEquals(DesignPlan.FREE, plan.plan());
        planService.consume(customer.getId(), plan); // 1 of 3 used, 2 remain

        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                tasks.add(() -> {
                    try {
                        planService.consume(customer.getId(), plan);
                        return true;
                    } catch (BusinessException e) {
                        assertEquals("DESIGN_002", e.getErrorCode().getCode());
                        return false;
                    }
                });
            }
            long successes = 0;
            for (Future<Boolean> result : pool.invokeAll(tasks)) {
                if (result.get()) {
                    successes++;
                }
            }
            assertEquals(2, successes);
            assertEquals(3, usedInDatabase(customer));
        } finally {
            pool.shutdownNow();
        }
    }

    // ── idempotency, privacy, deletion ───────────────────────────────────────────────

    @Test
    void sameIdempotencyKey_returnsTheSameGeneration_andChargesOnce() throws Exception {
        String key = UUID.randomUUID().toString();

        String first = body(mockMvc.perform(createRequest(customerToken, key)).andExpect(status().isAccepted()))
                .at("/data/id")
                .asText();
        String second = body(mockMvc.perform(createRequest(customerToken, key)).andExpect(status().isAccepted()))
                .at("/data/id")
                .asText();

        assertEquals(first, second);
        awaitFinal(customerToken, first);
        assertEquals(1, usedInDatabase(customer));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM design_generations", Integer.class));
    }

    @Test
    void someoneElsesGeneration_is404_forReadingDeletingAndReusingTheSource() throws Exception {
        String id = createOk(customerToken);
        awaitFinal(customerToken, id);

        mockMvc.perform(get("/api/v1/design/generations/" + id).header("Authorization", otherToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DESIGN_404"));
        mockMvc.perform(delete("/api/v1/design/generations/" + id).header("Authorization", otherToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(multipart("/api/v1/design/generations")
                        .param("sourceGenerationId", id)
                        .param("roomType", "LIVING")
                        .param("styleCode", "SCANDI")
                        .param("lengthM", "5")
                        .param("widthM", "4")
                        .param("heightM", "2.7")
                        .header("Authorization", otherToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DESIGN_404"));
        mockMvc.perform(get("/api/v1/design/generations").header("Authorization", otherToken))
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void anotherStyleForTheSameRoom_reusesTheSource_andAdminsAndBrigadesAreKeptOut() throws Exception {
        String id = createOk(customerToken);
        awaitFinal(customerToken, id);

        String second = body(mockMvc.perform(multipart("/api/v1/design/generations")
                                .param("sourceGenerationId", id)
                                .param("roomType", "LIVING")
                                .param("styleCode", "LOFT")
                                .param("lengthM", "6")
                                .param("widthM", "4")
                                .param("heightM", "2.7")
                                .header("Authorization", customerToken)
                                .header("Idempotency-Key", UUID.randomUUID().toString()))
                        .andExpect(status().isAccepted()))
                .at("/data/id")
                .asText();
        JsonNode done = awaitFinal(customerToken, second);

        assertEquals("DONE", done.at("/data/status").asText());
        assertEquals("LOFT", done.at("/data/style/code").asText());
        assertEquals(6.0, done.at("/data/room/lengthM").asDouble(), 0.001);
        assertEquals(
                id,
                jdbcTemplate.queryForObject(
                        "SELECT source_generation_id::text FROM design_generations WHERE id = ?::uuid",
                        String.class,
                        second));

        mockMvc.perform(get("/api/v1/design/quota").header("Authorization", adminToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void delete_inProgressIsConflict_finishedIsNoContent_andTheQuotaIsNotReturned() throws Exception {
        String id = createOk(customerToken);
        mockMvc.perform(delete("/api/v1/design/generations/" + id).header("Authorization", customerToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DESIGN_006"));

        awaitFinal(customerToken, id);
        mockMvc.perform(delete("/api/v1/design/generations/" + id).header("Authorization", customerToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/design/generations/" + id).header("Authorization", customerToken))
                .andExpect(status().isNotFound());
        assertEquals(1, usedInDatabase(customer), "deleting does not give the attempt back");
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM design_generations", Integer.class));
    }

    // ── validation ───────────────────────────────────────────────────────────────────

    @Test
    void invalidInput_isRejectedWithoutCharging() throws Exception {
        mockMvc.perform(createRequest(customerToken, null, Map.of("lengthM", "0.5")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DESIGN_003"))
                .andExpect(jsonPath("$.details.field").value("dimensions"));
        mockMvc.perform(createRequest(customerToken, null, Map.of("styleCode", "BAROQUE")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DESIGN_004"));
        mockMvc.perform(createRequest(customerToken, null, Map.of("roomType", "GARAGE")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DESIGN_004"));
        mockMvc.perform(createRequest(customerToken, null, Map.of("prompt", "a".repeat(501))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DESIGN_003"));
        mockMvc.perform(multipart("/api/v1/design/generations")
                        .file(new MockMultipartFile("photo", "x.txt", "text/plain", "hello".getBytes()))
                        .param("roomType", "LIVING")
                        .param("styleCode", "SCANDI")
                        .param("lengthM", "5")
                        .param("widthM", "4")
                        .param("heightM", "2.7")
                        .header("Authorization", customerToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DESIGN_003"))
                .andExpect(jsonPath("$.details.field").value("photo"))
                .andExpect(jsonPath("$.details.reason").value("type"));

        assertEquals(0, usedInDatabase(customer));
    }

    @Test
    void brigadesAndAnonymousUsers_cannotCreate() throws Exception {
        User brigade = user("design-brigade@example.com", "+77002220004", UserRole.BRIGADE);
        String brigadeToken =
                "Bearer " + jwtService.generateAccessToken(brigade.getId(), brigade.getEmail(), "BRIGADE");

        mockMvc.perform(createRequest(brigadeToken, null)).andExpect(status().isForbidden());
        mockMvc.perform(multipart("/api/v1/design/generations")).andExpect(status().isUnauthorized());
    }
}
