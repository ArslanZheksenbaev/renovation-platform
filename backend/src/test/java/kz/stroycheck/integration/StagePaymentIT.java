package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.dto.CreateMilestoneRequest;
import kz.stroycheck.entity.*;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.scheduler.PaymentAutoConfirmScheduler;
import kz.stroycheck.security.JwtService;
import kz.stroycheck.service.MilestoneService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Full direct-payment cycle (TZ-1, acceptance criteria 2, 3 and 8):
 * milestone accepted → "Paid" → "Received" → order COMPLETED, idempotent mark-paid, and auto-confirmation
 * after 7 days of silence with a warning one day before.
 */
@AutoConfigureMockMvc
@Import(StagePaymentIT.ClockTestConfig.class)
class StagePaymentIT extends BaseIntegrationTest {

    @TestConfiguration
    static class ClockTestConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(Instant.now(), ZoneId.of("Asia/Almaty"));
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BrigadeRepository brigadeRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private StagePaymentRepository paymentRepository;

    @Autowired
    private MilestoneService milestoneService;

    @Autowired
    private PaymentAutoConfirmScheduler autoConfirmScheduler;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private Clock clock;

    private User customer;
    private User brigade;
    private String customerToken;
    private String brigadeToken;
    private UUID orderId;
    private UUID milestoneId;

    @BeforeEach
    void setUp() {
        assertInstanceOf(MutableClock.class, clock, "services must use the test clock");
        ((MutableClock) clock).reset();

        customer = userRepository.save(User.builder()
                .email("pay-customer@example.com")
                .passwordHash("hash")
                .phone("+77001110001")
                .fullName("Customer")
                .role(UserRole.CUSTOMER)
                .build());
        brigade = userRepository.save(User.builder()
                .email("pay-brigade@example.com")
                .passwordHash("hash")
                .phone("+77001110002")
                .fullName("Brigade")
                .role(UserRole.BRIGADE)
                .build());
        brigadeRepository.save(BrigadeProfile.builder()
                .user(brigade)
                .kaspiPhone("+77001234567")
                .iban("KZ123456789012345678")
                .build());

        customerToken = "Bearer " + jwtService.generateAccessToken(customer.getId(), customer.getEmail(), "CUSTOMER");
        brigadeToken = "Bearer " + jwtService.generateAccessToken(brigade.getId(), brigade.getEmail(), "BRIGADE");

        Order order = orderRepository.save(Order.builder()
                .customer(customer)
                .title("Дом")
                .address("Абая 1")
                .city("Алматы")
                .totalAmount(150_000L)
                .status(OrderStatus.DRAFT)
                .build());
        orderId = order.getId();

        // Milestone creation also creates NOT_DUE stage payments
        milestoneId = milestoneService
                .createMilestones(
                        orderId,
                        customer.getId(),
                        List.of(new CreateMilestoneRequest("Фундамент", null, 150_000L, null, 0, null)))
                .get(0)
                .id();

        jdbcTemplate.update(
                "UPDATE orders SET brigade_id = ?, status = 'IN_PROGRESS' WHERE id = ?", brigade.getId(), orderId);
        jdbcTemplate.update("UPDATE milestones SET status = 'SUBMITTED' WHERE id = ?", milestoneId);
    }

    @AfterEach
    void resetClock() {
        ((MutableClock) clock).reset();
    }

    private StagePayment payment() {
        return paymentRepository.findByMilestoneId(milestoneId).orElseThrow();
    }

    private OrderStatus orderStatus() {
        return orderRepository.findById(orderId).orElseThrow().getStatus();
    }

    private String base() {
        return "/api/v1/orders/" + orderId + "/milestones/" + milestoneId;
    }

    private void acceptMilestone() throws Exception {
        assertEquals(StagePaymentStatus.NOT_DUE, payment().getStatus());
        mockMvc.perform(post(base() + "/confirm").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk());
        assertEquals(StagePaymentStatus.DUE, payment().getStatus());
    }

    private void markPaidKaspi(String idempotencyKey) throws Exception {
        mockMvc.perform(multipart(base() + "/payment/mark-paid")
                        .param("method", "KASPI_TRANSFER")
                        .header(HttpHeaders.AUTHORIZATION, customerToken)
                        .header("Idempotency-Key", idempotencyKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("MARKED_PAID"))
                .andExpect(jsonPath("$.data.method").value("KASPI_TRANSFER"));
    }

    private int notificationsTitled(String title) {
        Integer n =
                jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notifications WHERE title = ?", Integer.class, title);
        return n == null ? 0 : n;
    }

    @Test
    void fullCycle_Accepted_Paid_Received_CompletesOrder() throws Exception {
        acceptMilestone();
        assertEquals(OrderStatus.IN_PROGRESS, orderStatus(), "order is not completed until the payment is confirmed");

        // customer sees requisites while DUE, brigade does not
        mockMvc.perform(get("/api/v1/orders/" + orderId + "/payments").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payments[0].status").value("DUE"))
                .andExpect(jsonPath("$.data.payments[0].brigadeRequisites.kaspiPhone")
                        .value("+77001234567"))
                .andExpect(jsonPath("$.data.acceptedStages").value(1))
                .andExpect(jsonPath("$.data.paidAmount").value(0));
        mockMvc.perform(get("/api/v1/orders/" + orderId + "/payments").header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payments[0].brigadeRequisites").doesNotExist());

        // brigade cannot confirm before the customer pressed "Paid"
        mockMvc.perform(post(base() + "/payment/confirm").header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_001"));

        markPaidKaspi(UUID.randomUUID().toString());

        mockMvc.perform(post(base() + "/payment/confirm")
                        .header(HttpHeaders.AUTHORIZATION, brigadeToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.confirmedBy").value("BRIGADE"));

        assertEquals(OrderStatus.COMPLETED, orderStatus());
        assertEquals(
                150_000L,
                brigadeRepository.findByUserId(brigade.getId()).orElseThrow().getTotalEarned());
        mockMvc.perform(get("/api/v1/orders/" + orderId + "/payments").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(jsonPath("$.data.paidAmount").value(150000.0));
    }

    @Test
    void markPaid_SameIdempotencyKey_ProcessedOnce() throws Exception {
        acceptMilestone();
        String key = UUID.randomUUID().toString();

        markPaidKaspi(key);
        var firstMarkedAt = payment().getMarkedPaidAt();
        ((MutableClock) clock).advance(Duration.ofMinutes(5));
        markPaidKaspi(key); // replayed from cache, not 409 / not a second transition

        assertEquals(firstMarkedAt, payment().getMarkedPaidAt());
        assertEquals(1, notificationsTitled("Заказчик отметил оплату"));
    }

    @Test
    void wrongRoles_AreRejected() throws Exception {
        acceptMilestone();

        mockMvc.perform(multipart(base() + "/payment/mark-paid")
                        .param("method", "KASPI_TRANSFER")
                        .header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(base() + "/payment/dispute")
                        .header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"x\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void cashPayment_IsRejected() throws Exception {
        acceptMilestone();

        mockMvc.perform(multipart(base() + "/payment/mark-paid")
                        .param("method", "CASH")
                        .header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GENERAL_004"));
        assertEquals(StagePaymentStatus.DUE, payment().getStatus());
    }

    @Test
    void notReceived_OpensPaymentDispute_AndStopsAutoConfirm() throws Exception {
        acceptMilestone();
        markPaidKaspi(UUID.randomUUID().toString());

        mockMvc.perform(post(base() + "/payment/dispute")
                        .header(HttpHeaders.AUTHORIZATION, brigadeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Деньги не пришли\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISPUTED"));

        assertEquals(
                "PAYMENT",
                jdbcTemplate.queryForObject(
                        "SELECT dispute_type FROM disputes WHERE milestone_id = ?", String.class, milestoneId));

        ((MutableClock) clock).advance(Duration.ofDays(8));
        autoConfirmScheduler.run();
        assertEquals(StagePaymentStatus.DISPUTED, payment().getStatus());
        assertEquals(OrderStatus.IN_PROGRESS, orderStatus());
    }

    @Test
    void autoConfirm_AfterSevenDaysOfSilence_WithWarningOneDayBefore() throws Exception {
        acceptMilestone();
        markPaidKaspi(UUID.randomUUID().toString());
        MutableClock mutable = (MutableClock) clock;

        // day 5: nothing yet
        mutable.advance(Duration.ofDays(5));
        autoConfirmScheduler.run();
        assertNull(payment().getAutoConfirmWarnedAt());

        // day 6 (+1h): warning sent once, still MARKED_PAID
        mutable.advance(Duration.ofDays(1).plusHours(1));
        autoConfirmScheduler.run();
        autoConfirmScheduler.run();
        assertNotNull(payment().getAutoConfirmWarnedAt());
        assertEquals(StagePaymentStatus.MARKED_PAID, payment().getStatus());
        assertEquals(1, notificationsTitled("Оплата скоро будет подтверждена автоматически"));

        // day 7 (+1h): auto-confirmed, order completed
        mutable.advance(Duration.ofDays(1));
        autoConfirmScheduler.run();

        StagePayment p = payment();
        assertEquals(StagePaymentStatus.CONFIRMED, p.getStatus());
        assertEquals(PaymentConfirmedBy.AUTO, p.getConfirmedBy());
        assertEquals(OrderStatus.COMPLETED, orderStatus());
        assertEquals(1, notificationsTitled("Оплата подтверждена автоматически"));
    }
}
