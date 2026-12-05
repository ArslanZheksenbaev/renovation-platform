package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.dto.CreateMilestoneRequest;
import kz.stroycheck.dto.CriterionRequest;
import kz.stroycheck.entity.*;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.JwtService;
import kz.stroycheck.service.MilestoneService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * TZ-2 end to end: criteria → photo per criterion → review → REWORK → resubmission (timer restarts) →
 * 3rd refusal opens a dispute → admin decision PARTIAL changes the stage payment and is journaled.
 */
@AutoConfigureMockMvc
@TestPropertySource(
        properties = "stroycheck.contracts.require-signed-for-work=false") // the contract gate is covered by
// MilestoneServiceTest
class AcceptanceFlowIT extends BaseIntegrationTest {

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
    private MilestoneService milestoneService;

    @Autowired
    private JwtService jwtService;

    private String customerToken;
    private String brigadeToken;
    private String adminToken;
    private UUID orderId;
    private UUID milestoneId;
    private UUID photoCriterionId;
    private UUID plainCriterionId;

    @BeforeEach
    void setUp() {
        when(storageService.upload(anyString(), any(), anyString())).thenReturn("milestones/photo.jpg");
        when(storageService.getPublicUrl(anyString(), anyString())).thenReturn("http://minio/photo.jpg");
        when(storageService.getPresignedUrl(anyString(), anyString())).thenReturn("http://minio/photo.jpg");

        User customer = save("acc-customer@example.com", "+77002220001", UserRole.CUSTOMER);
        User brigade = save("acc-brigade@example.com", "+77002220002", UserRole.BRIGADE);
        User admin = save("acc-admin@example.com", "+77002220003", UserRole.ADMIN);
        customerToken = token(customer);
        brigadeToken = token(brigade);
        adminToken = token(admin);

        Order order = orderRepository.save(Order.builder()
                .customer(customer)
                .title("Ремонт")
                .address("Абая 1")
                .city("Алматы")
                .totalAmount(150_000L)
                .status(OrderStatus.DRAFT)
                .build());
        orderId = order.getId();
        milestoneId = milestoneService
                .createMilestones(
                        orderId,
                        customer.getId(),
                        List.of(new CreateMilestoneRequest(
                                "Плитка",
                                null,
                                150_000L,
                                null,
                                0,
                                null,
                                List.of(
                                        new CriterionRequest("Швы ровные", true),
                                        new CriterionRequest("Нет пустот", false)))))
                .get(0)
                .id();
        List<UUID> ids = jdbcTemplate.queryForList(
                "SELECT id FROM milestone_criteria WHERE milestone_id = ? ORDER BY sort_order",
                UUID.class,
                milestoneId);
        photoCriterionId = ids.get(0);
        plainCriterionId = ids.get(1);
        jdbcTemplate.update(
                "UPDATE orders SET brigade_id = ?, status = 'IN_PROGRESS' WHERE id = ?", brigade.getId(), orderId);
    }

    private User save(String email, String phone, UserRole role) {
        return userRepository.save(User.builder()
                .email(email)
                .passwordHash("hash")
                .phone(phone)
                .fullName(role.name())
                .role(role)
                .build());
    }

    private String token(User u) {
        return "Bearer "
                + jwtService.generateAccessToken(
                        u.getId(), u.getEmail(), u.getRole().name());
    }

    private String base() {
        return "/api/v1/orders/" + orderId + "/milestones/" + milestoneId;
    }

    private Milestone milestone() {
        return milestoneRepository.findById(milestoneId).orElseThrow();
    }

    private void submit() throws Exception {
        mockMvc.perform(post(base() + "/submit").header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));
    }

    private void refuse(String comment) throws Exception {
        // after the 1st round the plain criterion stays MET, only the photo criterion is checked again
        String body = milestone().getReworkCount() == 0
                ? "{\"results\":[{\"criterionId\":\"" + photoCriterionId + "\",\"result\":\"NOT_MET\",\"comment\":\""
                        + comment + "\"},{\"criterionId\":\"" + plainCriterionId + "\",\"result\":\"MET\"}]}"
                : "{\"results\":[{\"criterionId\":\"" + photoCriterionId + "\",\"result\":\"NOT_MET\",\"comment\":\""
                        + comment + "\"}]}";
        mockMvc.perform(post(base() + "/review")
                        .header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }

    private List<String> journalTypes() {
        return jdbcTemplate.queryForList(
                "SELECT type FROM milestone_events WHERE milestone_id = ? ORDER BY created_at",
                String.class,
                milestoneId);
    }

    @Test
    void reworkCycle_ThenDispute_ThenPartialDecision() throws Exception {
        // criteria are visible to the brigade
        mockMvc.perform(get(base() + "/criteria").header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        // photo_required criterion without a photo → cannot submit
        mockMvc.perform(post(base() + "/submit").header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CRITERIA_003"));

        mockMvc.perform(multipart(base() + "/media")
                        .file(new MockMultipartFile("files", "p.jpg", "image/jpeg", new byte[] {1, 2, 3}))
                        .param("criterionId", photoCriterionId.toString())
                        .header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.media[0].criterionId").value(photoCriterionId.toString()))
                .andExpect(jsonPath("$.data.media[0].exifWarning").value(true));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT sha256 FROM milestone_media WHERE milestone_id = ?", String.class, milestoneId));

        // round 1: refused → REWORK
        submit();
        OffsetDateTime firstDeadline = milestone().getAutoConfirmAt();
        refuse("Швы кривые");
        assertEquals(MilestoneStatus.REWORK, milestone().getStatus());
        assertNull(milestone().getAutoConfirmAt());
        assertEquals(
                "MET",
                jdbcTemplate.queryForObject(
                        "SELECT result FROM milestone_criteria WHERE id = ?", String.class, plainCriterionId));

        Thread.sleep(5); // make the second submission time strictly later
        submit();
        assertTrue(milestone().getAutoConfirmAt().isAfter(firstDeadline), "48h timer restarts on resubmission");
        assertEquals(
                "PENDING",
                jdbcTemplate.queryForObject(
                        "SELECT result FROM milestone_criteria WHERE id = ?", String.class, photoCriterionId));
        // NOT_MET without a comment is rejected
        mockMvc.perform(post(base() + "/review")
                        .header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"results\":[{\"criterionId\":\"" + photoCriterionId
                                + "\",\"result\":\"NOT_MET\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MILESTONE_005"));

        // round 2: refused → REWORK; round 3: refused → dispute
        refuse("Всё ещё кривые");
        assertEquals(MilestoneStatus.REWORK, milestone().getStatus());
        submit();
        refuse("Третий раз");
        assertEquals(MilestoneStatus.DISPUTED, milestone().getStatus());
        assertEquals(3, milestone().getReworkCount());
        assertEquals(
                OrderStatus.DISPUTED,
                orderRepository.findById(orderId).orElseThrow().getStatus());

        MvcResult disputes = mockMvc.perform(get("/api/v1/disputes").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode dispute = objectMapper
                .readTree(disputes.getResponse().getContentAsString())
                .at("/data/items/0");
        assertEquals("MILESTONE", dispute.get("type").asText());
        assertEquals(
                photoCriterionId.toString(), dispute.get("criterionIds").get(0).asText());

        // admin: decision without justification is rejected, PARTIAL lowers the payment
        String disputeUrl = "/api/v1/disputes/" + dispute.get("id").asText() + "/resolve";
        mockMvc.perform(post(disputeUrl)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNotes\":\" \",\"outcome\":\"ACCEPTED\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(disputeUrl)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNotes\":\"Швы частично кривые, скидка\",\"outcome\":\"PARTIAL\","
                                + "\"partialAmount\":120000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("PARTIAL"));

        assertEquals(MilestoneStatus.CONFIRMED, milestone().getStatus());
        StagePayment payment = paymentRepository.findByMilestoneId(milestoneId).orElseThrow();
        assertEquals(0, new BigDecimal("120000").compareTo(payment.getAmount()));
        assertEquals(StagePaymentStatus.DUE, payment.getStatus());
        assertEquals(
                OrderStatus.IN_PROGRESS,
                orderRepository.findById(orderId).orElseThrow().getStatus());

        List<String> journal = journalTypes();
        assertTrue(
                journal.containsAll(List.of(
                        "MEDIA_UPLOADED",
                        "SUBMITTED",
                        "REVIEWED",
                        "REWORK_REQUESTED",
                        "DISPUTE_OPENED",
                        "PAYMENT_AMOUNT_CHANGED",
                        "CONFIRMED",
                        "PAYMENT_DUE",
                        "DISPUTE_RESOLVED")),
                journal.toString());
        assertTrue(journal.indexOf("PAYMENT_AMOUNT_CHANGED") < journal.indexOf("PAYMENT_DUE"));

        mockMvc.perform(get(base() + "/events").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].type").value("MEDIA_UPLOADED"));
    }

    @Test
    void reworkRequiredDecision_ReturnsToRework_WithDeadline() throws Exception {
        mockMvc.perform(multipart(base() + "/media")
                        .file(new MockMultipartFile("files", "p.jpg", "image/jpeg", new byte[] {1}))
                        .param("criterionId", photoCriterionId.toString())
                        .header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(status().isOk());
        submit();
        mockMvc.perform(post(base() + "/dispute")
                        .header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Пустоты\",\"criterionIds\":[\"" + plainCriterionId + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISPUTED"));

        String disputeId = jdbcTemplate.queryForObject(
                "SELECT id::text FROM disputes WHERE milestone_id = ?", String.class, milestoneId);
        OffsetDateTime due = OffsetDateTime.now().plusDays(5);
        mockMvc.perform(post("/api/v1/disputes/" + disputeId + "/resolve")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNotes\":\"Нужно перебить плитку\",\"outcome\":\"REWORK_REQUIRED\","
                                + "\"reworkDueAt\":\"" + due + "\"}"))
                .andExpect(status().isOk());

        Milestone m = milestone();
        assertEquals(MilestoneStatus.REWORK, m.getStatus());
        assertNotNull(m.getReworkDueAt());
        // the brigade fixes and submits again; photos stay linked to the criterion
        submit();
    }

    @Test
    void brigadeProposal_AcceptedByCustomer() throws Exception {
        mockMvc.perform(post(base() + "/criteria/proposals")
                        .header(HttpHeaders.AUTHORIZATION, brigadeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"criterionId\":\"" + plainCriterionId + "\",\"text\":\"Пустоты не более 5%\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.proposedText").value("Пустоты не более 5%"));

        mockMvc.perform(post(base() + "/criteria/" + plainCriterionId + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.text").value("Пустоты не более 5%"));

        mockMvc.perform(get("/api/v1/criteria-templates").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].code").value("SCREED"));
    }
}
