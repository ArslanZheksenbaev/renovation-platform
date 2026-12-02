package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Negotiation of the milestone split before the brigade accepts the order: split limits, acceptance bound to the
 * milestone revision, brigade's counter-proposal accepted by the customer.
 */
@AutoConfigureMockMvc
class MilestoneSplitIT extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private MilestoneRepository milestoneRepository;

    @Autowired
    private StagePaymentRepository paymentRepository;

    @Autowired
    private JwtService jwtService;

    private User brigade;
    private String customerToken;
    private String brigadeToken;
    private UUID orderId;

    @BeforeEach
    void setUp() {
        User customer = userRepository.save(User.builder()
                .email("split-customer@example.com")
                .passwordHash("hash")
                .phone("+77001110011")
                .fullName("Customer")
                .role(UserRole.CUSTOMER)
                .build());
        brigade = userRepository.save(User.builder()
                .email("split-brigade@example.com")
                .passwordHash("hash")
                .phone("+77001110012")
                .fullName("Brigade")
                .role(UserRole.BRIGADE)
                .build());
        customerToken = "Bearer " + jwtService.generateAccessToken(customer.getId(), customer.getEmail(), "CUSTOMER");
        brigadeToken = "Bearer " + jwtService.generateAccessToken(brigade.getId(), brigade.getEmail(), "BRIGADE");

        orderId = orderRepository
                .save(Order.builder()
                        .customer(customer)
                        .title("Квартира")
                        .address("Абая 1")
                        .city("Алматы")
                        .totalAmount(1_000_000L)
                        .status(OrderStatus.DRAFT)
                        .build())
                .getId();
    }

    private String milestones(long a1, long a2, long a3) {
        return "[{\"title\":\"Демонтаж\",\"amount\":" + a1 + ",\"sortOrder\":0},"
                + "{\"title\":\"Основные работы\",\"amount\":" + a2 + ",\"sortOrder\":1},"
                + "{\"title\":\"Финиш\",\"amount\":" + a3 + ",\"sortOrder\":2}]";
    }

    private void createMilestones(long a1, long a2, long a3) throws Exception {
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/milestones")
                        .header("Authorization", customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(milestones(a1, a2, a3)))
                .andExpect(status().isCreated());
    }

    private JsonNode order(String token) throws Exception {
        String body = mockMvc.perform(get("/api/v1/orders/" + orderId).header("Authorization", token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).path("data");
    }

    private void assignBrigade() {
        jdbcTemplate.update(
                "UPDATE orders SET brigade_id = ?, status = 'PENDING_BRIGADE' WHERE id = ?", brigade.getId(), orderId);
    }

    @Test
    void unbalancedSplitIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/milestones")
                        .header("Authorization", customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(milestones(50_000, 50_000, 900_000)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MILESTONE_007"));
    }

    @Test
    void brigadeCannotAcceptMilestonesItHasNotSeen() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        assignBrigade();
        int seen = order(brigadeToken).path("milestonesRevision").asInt();

        // The customer changes the split while the brigade is looking at the order
        createMilestones(300_000, 400_000, 300_000);

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/accept")
                        .header("Authorization", brigadeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"milestonesRevision\":" + seen + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_006"));

        int current = order(brigadeToken).path("milestonesRevision").asInt();
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/accept")
                        .header("Authorization", brigadeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"milestonesRevision\":" + current + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    void acceptedCounterProposalUpdatesMilestonesAndActivatesOrder() throws Exception {
        createMilestones(200_000, 400_000, 400_000);
        assignBrigade();
        JsonNode order = order(brigadeToken);
        int revision = order.path("milestonesRevision").asInt();
        List<UUID> ids = java.util.stream.StreamSupport.stream(
                        order.path("milestones").spliterator(), false)
                .map(m -> UUID.fromString(m.path("id").asText()))
                .toList();

        String proposal = "{\"baseRevision\":" + revision + ",\"comment\":\"Основные работы дороже\",\"items\":["
                + "{\"milestoneId\":\"" + ids.get(0) + "\",\"amount\":150000},"
                + "{\"milestoneId\":\"" + ids.get(1) + "\",\"amount\":500000},"
                + "{\"milestoneId\":\"" + ids.get(2) + "\",\"amount\":350000}]}";
        String created = mockMvc.perform(post("/api/v1/orders/" + orderId + "/split-proposals")
                        .header("Authorization", brigadeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(proposal))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String proposalId =
                objectMapper.readTree(created).path("data").path("id").asText();

        mockMvc.perform(get("/api/v1/orders/" + orderId + "/split-proposals").header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].items[1].oldAmount").value(400000))
                .andExpect(jsonPath("$.data[0].items[1].amount").value(500000));

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/split-proposals/" + proposalId + "/accept")
                        .header("Authorization", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"));

        assertEquals(
                OrderStatus.ACTIVE,
                orderRepository.findById(orderId).orElseThrow().getStatus());
        List<Milestone> saved = milestoneRepository.findByOrderIdOrderBySortOrderAsc(orderId);
        assertEquals(
                List.of(150_000L, 500_000L, 350_000L),
                saved.stream().map(Milestone::getAmount).toList());
        assertEquals(
                0,
                BigDecimal.valueOf(500_000)
                        .compareTo(paymentRepository
                                .findByMilestoneId(ids.get(1))
                                .orElseThrow()
                                .getAmount()));
    }
}
