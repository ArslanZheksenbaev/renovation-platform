package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import kz.stroycheck.dto.CreateMilestoneRequest;
import kz.stroycheck.entity.MilestoneEventType;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.service.MilestoneEventService;
import kz.stroycheck.service.MilestoneService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

/**
 * TZ-2, acceptance criterion: UPDATE, DELETE and TRUNCATE on milestone_events fail, even for the table owner
 * (the test database user owns the table and is a superuser).
 */
class MilestoneEventsAppendOnlyIT extends BaseIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private MilestoneService milestoneService;

    @Autowired
    private MilestoneEventService eventService;

    private UUID milestoneId;

    @BeforeEach
    void setUp() {
        User customer = userRepository.save(User.builder()
                .email("journal@example.com")
                .passwordHash("hash")
                .phone("+77001119999")
                .fullName("Customer")
                .role(UserRole.CUSTOMER)
                .build());
        Order order = orderRepository.save(Order.builder()
                .customer(customer)
                .title("Дом")
                .address("Абая 1")
                .city("Алматы")
                .totalAmount(1000L)
                .status(OrderStatus.DRAFT)
                .build());
        milestoneId = milestoneService
                .createMilestones(
                        order.getId(),
                        customer.getId(),
                        List.of(new CreateMilestoneRequest("Этап", null, 1000L, null, 0, null)))
                .get(0)
                .id();
        eventService.record(milestoneId, customer.getId(), MilestoneEventType.SUBMITTED, "round", 1);
    }

    private int count() {
        Integer n = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM milestone_events", Integer.class);
        return n == null ? 0 : n;
    }

    @Test
    void insertAndSelectWork() {
        assertEquals(1, count());
        assertEquals(
                "1",
                jdbcTemplate.queryForObject(
                        "SELECT payload->>'round' FROM milestone_events WHERE milestone_id = ?",
                        String.class,
                        milestoneId));
    }

    @Test
    void updateFails() {
        DataAccessException ex = assertThrows(
                DataAccessException.class, () -> jdbcTemplate.update("UPDATE milestone_events SET type = 'CONFIRMED'"));
        assertTrue(ex.getMostSpecificCause().getMessage().contains("append-only"));
        assertEquals("SUBMITTED", jdbcTemplate.queryForObject("SELECT type FROM milestone_events", String.class));
    }

    @Test
    void deleteFails() {
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update("DELETE FROM milestone_events"));
        assertEquals(1, count());
    }

    @Test
    void truncateFails() {
        assertThrows(DataAccessException.class, () -> jdbcTemplate.execute("TRUNCATE milestone_events"));
        assertEquals(1, count());
    }

    @Test
    void milestoneWithEventsCannotBeDeleted() {
        assertThrows(
                DataAccessException.class,
                () -> jdbcTemplate.update("DELETE FROM milestones WHERE id = ?", milestoneId));
    }
}
