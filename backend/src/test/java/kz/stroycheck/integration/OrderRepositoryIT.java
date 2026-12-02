package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

public class OrderRepositoryIT extends BaseIntegrationTest {

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private UserRepository userRepository;

    private User customer;

    @BeforeEach
    void setUp() {
        orderRepository.deleteAll();
        userRepository.deleteAll();

        customer = User.builder()
                .email("customer.order@example.com")
                .passwordHash("hash")
                .phone("+77001112277")
                .fullName("Customer")
                .role(UserRole.CUSTOMER)
                .build();
        userRepository.save(customer);
    }

    @Test
    void saveAndFindOrdersByCustomerId() {
        Order order1 = Order.builder()
                .title("Order 1")
                .description("Description")
                .totalAmount(1000L)
                .address("Test Address")
                .city("Almaty")
                .customer(customer)
                .status(OrderStatus.ACTIVE)
                .build();
        orderRepository.save(order1);

        Order order2 = Order.builder()
                .title("Order 2")
                .description("Description")
                .totalAmount(2000L)
                .address("Test Address")
                .city("Almaty")
                .customer(customer)
                .status(OrderStatus.DRAFT)
                .build();
        orderRepository.save(order2);

        Page<Order> page =
                orderRepository.findByCustomerIdOrderByCreatedAtDesc(customer.getId(), PageRequest.of(0, 10));

        assertNotNull(page);
        assertEquals(2, page.getTotalElements());
    }

    @Test
    void filterOrdersByStatus() {
        Order order1 = Order.builder()
                .title("Published Order")
                .totalAmount(1000L)
                .address("Test Address")
                .city("Almaty")
                .customer(customer)
                .status(OrderStatus.ACTIVE)
                .build();
        orderRepository.save(order1);

        Page<Order> page = orderRepository.findByStatus(OrderStatus.ACTIVE, PageRequest.of(0, 10));

        assertEquals(1, page.getTotalElements());
        assertEquals("Published Order", page.getContent().get(0).getTitle());
    }
}
