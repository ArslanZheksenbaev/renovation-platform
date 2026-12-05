package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.Specialization;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Order publication, the brigade feed and brigade responses (TZ-4): the full path from publication to a chosen
 * response, hidden address, double selection, the unverified-brigade fix (K-1).
 */
@AutoConfigureMockMvc
class OrderResponsesIT extends BaseIntegrationTest {

    private static final String ADDRESS = "Абая 1, кв. 5";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BrigadeRepository brigadeRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private JwtService jwtService;

    private User brigade1;
    private User brigade2;
    private String customerToken;
    private String brigade1Token;
    private String brigade2Token;
    private UUID orderId;

    @BeforeEach
    void setUp() throws Exception {
        User customer = userRepository.save(User.builder()
                .email("resp-customer@example.com")
                .passwordHash("hash")
                .phone("+77001110021")
                .fullName("Айгерим Сериккызы")
                .role(UserRole.CUSTOMER)
                .city("Алматы")
                .build());
        brigade1 = verifiedBrigade("resp-brigade1@example.com", "+77001110022", "Бригада Один", true);
        brigade2 = verifiedBrigade("resp-brigade2@example.com", "+77001110023", "Бригада Два", true);
        customerToken = token(customer, "CUSTOMER");
        brigade1Token = token(brigade1, "BRIGADE");
        brigade2Token = token(brigade2, "BRIGADE");

        String created = mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Ванная\",\"description\":\"Плитка\",\"address\":\"" + ADDRESS
                                + "\",\"city\":\"Алматы\",\"totalAmount\":1000000,\"specializations\":[\"TILING\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.specializations[0]").value("TILING"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        orderId = UUID.fromString(
                objectMapper.readTree(created).path("data").path("id").asText());
    }

    private User verifiedBrigade(String email, String phone, String name, boolean verified) {
        User user = userRepository.save(User.builder()
                .email(email)
                .passwordHash("hash")
                .phone(phone)
                .fullName(name)
                .role(UserRole.BRIGADE)
                .city("Алматы")
                .build());
        brigadeRepository.save(BrigadeProfile.builder()
                .user(user)
                .isVerified(verified)
                .specializations(List.of(Specialization.TILING))
                .build());
        return user;
    }

    private String token(User user, String role) {
        return "Bearer " + jwtService.generateAccessToken(user.getId(), user.getEmail(), role);
    }

    private String milestones(long a1, long a2, long a3) {
        String criteria = ",\"criteria\":[{\"text\":\"Ровная поверхность\",\"photoRequired\":true}]";
        return "[{\"title\":\"Демонтаж\",\"amount\":" + a1 + ",\"sortOrder\":0" + criteria + "},"
                + "{\"title\":\"Основные работы\",\"amount\":" + a2 + ",\"sortOrder\":1" + criteria + "},"
                + "{\"title\":\"Финиш\",\"amount\":" + a3 + ",\"sortOrder\":2" + criteria + "}]";
    }

    private void createMilestones(long a1, long a2, long a3) throws Exception {
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/milestones")
                        .header("Authorization", customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(milestones(a1, a2, a3)))
                .andExpect(status().isCreated());
    }

    private void publish() throws Exception {
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/publish").header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.responsesCount").value(0));
    }

    private JsonNode getData(String url, String token) throws Exception {
        String body = mockMvc.perform(get(url).header("Authorization", token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).path("data");
    }

    private JsonNode feedCard(String token) throws Exception {
        return getData("/api/v1/orders/feed/" + orderId, token);
    }

    private JsonNode respond(String token, String body, int expectedStatus) throws Exception {
        String response = mockMvc.perform(post("/api/v1/orders/" + orderId + "/responses")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().is(expectedStatus))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(response);
    }

    private String ownSplit(int revision, List<JsonNode> milestones, long a1, long a2, long a3) {
        return "{\"baseRevision\":" + revision + ",\"comment\":\"Свои суммы\",\"items\":["
                + "{\"milestoneId\":\"" + milestones.get(0).path("id").asText() + "\",\"amount\":" + a1 + "},"
                + "{\"milestoneId\":\"" + milestones.get(1).path("id").asText() + "\",\"amount\":" + a2
                + ",\"dueDate\":\"2027-03-01\"},"
                + "{\"milestoneId\":\"" + milestones.get(2).path("id").asText() + "\",\"amount\":" + a3 + "}]}";
    }

    private List<JsonNode> milestonesOf(JsonNode card) {
        return StreamSupport.stream(card.path("milestones").spliterator(), false)
                .toList();
    }

    private String selectUrl(String responseId) {
        return "/api/v1/orders/" + orderId + "/responses/" + responseId + "/select";
    }

    @Test
    void fullPath_publish_respond_changeMilestones_update_select_contract() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        publish();

        // the feed shows the order to a verified brigade of the city, without the address
        String feedBody = mockMvc.perform(get("/api/v1/orders/feed").header("Authorization", brigade1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value(orderId.toString()))
                .andExpect(jsonPath("$.data.items[0].customerFirstName").value("Айгерим"))
                .andExpect(jsonPath("$.data.items[0].responsesCount").value(0))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertFalse(feedBody.contains(ADDRESS));
        assertFalse(feedBody.contains("resp-customer@example.com"));

        JsonNode card = feedCard(brigade1Token);
        assertFalse(card.toString().contains(ADDRESS));
        int revision = card.path("milestonesRevision").asInt();
        List<JsonNode> milestones = milestonesOf(card);

        // brigade 1 agrees with the customer's split, brigade 2 proposes its own
        JsonNode agreed = respond(brigade1Token, "{\"baseRevision\":" + revision + ",\"comment\":\"Готовы\"}", 200)
                .path("data");
        assertTrue(agreed.path("agreesWithCustomerSplit").asBoolean());
        String response1 = agreed.path("id").asText();
        JsonNode own = respond(brigade2Token, ownSplit(revision, milestones, 150_000, 500_000, 350_000), 200)
                .path("data");
        assertFalse(own.path("agreesWithCustomerSplit").asBoolean());
        assertEquals(500_000, own.path("items").get(1).path("amount").asLong());
        assertEquals(400_000, own.path("items").get(1).path("oldAmount").asLong());

        JsonNode responses = getData("/api/v1/orders/" + orderId + "/responses", customerToken);
        assertEquals(2, responses.size());
        assertEquals(
                2,
                getData("/api/v1/orders/" + orderId, customerToken)
                        .path("responsesCount")
                        .asInt());
        // a brigade sees only its own response
        assertEquals(
                1,
                getData("/api/v1/orders/" + orderId + "/responses", brigade2Token)
                        .size());

        // the customer changes the milestones: both responses become stale and cannot be chosen
        createMilestones(300_000, 400_000, 300_000);
        responses = getData("/api/v1/orders/" + orderId + "/responses", customerToken);
        assertTrue(responses.get(0).path("stale").asBoolean());
        assertTrue(responses.get(1).path("stale").asBoolean());
        mockMvc.perform(post(selectUrl(response1)).header("Authorization", customerToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_006"));
        // and a response made for the old milestones is refused
        respond(brigade1Token, "{\"baseRevision\":" + revision + "}", 409);

        // brigade 1 updates its response for the new milestones and becomes selectable again
        int newRevision = feedCard(brigade1Token).path("milestonesRevision").asInt();
        assertEquals(revision + 1, newRevision);
        JsonNode updated = respond(brigade1Token, "{\"baseRevision\":" + newRevision + "}", 200)
                .path("data");
        assertEquals(response1, updated.path("id").asText());
        assertFalse(updated.path("stale").asBoolean());
        assertEquals(
                1,
                getData("/api/v1/orders/" + orderId + "/responses", brigade1Token)
                        .size());

        mockMvc.perform(post(selectUrl(response1)).header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.brigadeId").value(brigade1.getId().toString()));

        assertEquals(
                OrderStatus.ACTIVE,
                orderRepository.findById(orderId).orElseThrow().getStatus());
        // the address is visible to the chosen brigade now; the other brigade stays outside
        mockMvc.perform(get("/api/v1/orders/" + orderId).header("Authorization", brigade1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.address").value(ADDRESS));
        mockMvc.perform(get("/api/v1/orders/" + orderId).header("Authorization", brigade2Token))
                .andExpect(status().isForbidden());
        // the other response is closed
        JsonNode closed = getData("/api/v1/orders/" + orderId + "/responses", brigade2Token);
        assertEquals("CLOSED", closed.get(0).path("status").asText());

        // the contract is created as usual
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/contracts").header("Authorization", customerToken))
                .andExpect(status().isCreated());
    }

    @Test
    void ownSplitIsAppliedToMilestonesOnSelect() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        publish();
        JsonNode card = feedCard(brigade2Token);
        int revision = card.path("milestonesRevision").asInt();
        String responseId = respond(
                        brigade2Token, ownSplit(revision, milestonesOf(card), 150_000, 500_000, 350_000), 200)
                .path("data")
                .path("id")
                .asText();

        mockMvc.perform(post(selectUrl(responseId)).header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.milestonesRevision").value(revision + 1))
                .andExpect(jsonPath("$.data.milestones[0].amount").value(150_000))
                .andExpect(jsonPath("$.data.milestones[1].amount").value(500_000))
                .andExpect(jsonPath("$.data.milestones[1].dueDate").value("2027-03-01"))
                .andExpect(jsonPath("$.data.milestones[2].amount").value(350_000));
    }

    @Test
    void anotherAmountIsRejected() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        publish();
        JsonNode card = feedCard(brigade1Token);

        JsonNode error = respond(
                brigade1Token,
                ownSplit(card.path("milestonesRevision").asInt(), milestonesOf(card), 200_000, 500_000, 400_000),
                400);

        assertEquals("ORDER_005", error.path("code").asText());
    }

    @Test
    void doubleSelectReturnsConflict() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        publish();
        int revision = feedCard(brigade1Token).path("milestonesRevision").asInt();
        String responseId = respond(brigade1Token, "{\"baseRevision\":" + revision + "}", 200)
                .path("data")
                .path("id")
                .asText();

        mockMvc.perform(post(selectUrl(responseId)).header("Authorization", customerToken))
                .andExpect(status().isOk());
        mockMvc.perform(post(selectUrl(responseId)).header("Authorization", customerToken))
                .andExpect(status().isConflict());
    }

    @Test
    void publishedOrderIsNotOpenedThroughOrdersEndpointByForeignBrigade() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        publish();

        mockMvc.perform(get("/api/v1/orders/" + orderId).header("Authorization", brigade1Token))
                .andExpect(status().isForbidden());
    }

    @Test
    void unverifiedBrigadeHasNoFeed() throws Exception {
        User unverified = verifiedBrigade("resp-unverified@example.com", "+77001110024", "Неверифицирована", false);
        createMilestones(200_000, 400_000, 400_000);
        publish();

        mockMvc.perform(get("/api/v1/orders/feed").header("Authorization", token(unverified, "BRIGADE")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BRIGADE_002"));
    }

    @Test
    void publishWithoutMilestonesIsRefused() throws Exception {
        // no milestones, specializations are there
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/publish").header("Authorization", customerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ORDER_011"));
        orderRepository.findById(orderId).ifPresent(o -> assertEquals(OrderStatus.DRAFT, o.getStatus()));
    }

    @Test
    void rejectedBrigadeCannotRespondAgainUntilRepublished() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        publish();
        int revision = feedCard(brigade1Token).path("milestonesRevision").asInt();
        String responseId = respond(brigade1Token, "{\"baseRevision\":" + revision + "}", 200)
                .path("data")
                .path("id")
                .asText();

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/responses/" + responseId + "/reject")
                        .header("Authorization", customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Дорого\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));

        JsonNode error = respond(brigade1Token, "{\"baseRevision\":" + revision + "}", 409);
        assertEquals("ORDER_016", error.path("code").asText());
    }

    @Test
    void unpublishClosesResponsesAndWithdrawWorksBeforeThat() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        publish();
        int revision = feedCard(brigade1Token).path("milestonesRevision").asInt();
        respond(brigade1Token, "{\"baseRevision\":" + revision + "}", 200);
        respond(brigade2Token, "{\"baseRevision\":" + revision + "}", 200);

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/responses/mine/withdraw")
                        .header("Authorization", brigade2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/unpublish").header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"));

        JsonNode mine = getData("/api/v1/responses/mine", brigade1Token).path("items");
        assertEquals("CLOSED", mine.get(0).path("status").asText());
        // the order has left the feed
        mockMvc.perform(get("/api/v1/orders/feed").header("Authorization", brigade1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty());
    }

    @Test
    void assignBrigade_UnverifiedBrigadeIsRefused() throws Exception {
        User unverified = verifiedBrigade("resp-unverified2@example.com", "+77001110025", "Неверифицирована", false);

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/assign-brigade")
                        .header("Authorization", customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"brigadeUserId\":\"" + unverified.getId() + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BRIGADE_002"));

        assertEquals(
                OrderStatus.DRAFT,
                orderRepository.findById(orderId).orElseThrow().getStatus());
    }

    @Test
    void feedIsPaged() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        publish();
        String created = mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Кухня\",\"address\":\"Абая 2\",\"city\":\"Алматы\","
                                + "\"totalAmount\":1000000,\"specializations\":[\"TILING\"]}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID second = UUID.fromString(
                objectMapper.readTree(created).path("data").path("id").asText());
        mockMvc.perform(post("/api/v1/orders/" + second + "/milestones")
                        .header("Authorization", customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(milestones(200_000, 400_000, 400_000)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/orders/" + second + "/publish").header("Authorization", customerToken))
                .andExpect(status().isOk());

        JsonNode first = getData("/api/v1/orders/feed?size=1&page=0", brigade1Token);
        JsonNode next = getData("/api/v1/orders/feed?size=1&page=1", brigade1Token);

        assertEquals(2, first.path("total").asInt());
        assertEquals(1, first.path("items").size());
        assertEquals(1, next.path("items").size());
        assertEquals(second.toString(), first.path("items").get(0).path("id").asText());
        assertEquals(orderId.toString(), next.path("items").get(0).path("id").asText());
        assertEquals(3, next.path("items").get(0).path("milestonesCount").asInt());
    }

    @Test
    void withdrawnResponseCannotBeSelected() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        publish();
        int revision = feedCard(brigade1Token).path("milestonesRevision").asInt();
        String responseId = respond(brigade1Token, "{\"baseRevision\":" + revision + "}", 200)
                .path("data")
                .path("id")
                .asText();
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/responses/mine/withdraw")
                        .header("Authorization", brigade1Token))
                .andExpect(status().isOk());

        mockMvc.perform(post(selectUrl(responseId)).header("Authorization", customerToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_015"));
        assertEquals(
                OrderStatus.PUBLISHED,
                orderRepository.findById(orderId).orElseThrow().getStatus());
    }

    @Test
    void replacingMilestonesOfPublishedOrderRequiresCriteria() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        publish();

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/milestones")
                        .header("Authorization", customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"title\":\"Все работы\",\"amount\":1000000,\"sortOrder\":0}]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ORDER_011"));
    }

    @Test
    void splitPolicyTellsWhetherResponsesAreEnabled() throws Exception {
        mockMvc.perform(get("/api/v1/orders/split-policy").header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.responsesEnabled").value(true))
                .andExpect(jsonPath("$.data.responsesMaxPerOrder").value(15));
    }
}
