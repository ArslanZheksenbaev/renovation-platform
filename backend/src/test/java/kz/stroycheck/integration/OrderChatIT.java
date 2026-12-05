package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import kz.stroycheck.entity.*;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/**
 * Order conversation (TZ-8): text and photo messages, reading by the other side, idempotent retry,
 * access rules, unread counters and the unread badge in "My orders".
 */
@AutoConfigureMockMvc
class OrderChatIT extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private JwtService jwtService;

    private User customer;
    private User brigade;
    private String customerToken;
    private String brigadeToken;
    private String adminToken;
    private String strangerToken;
    private UUID orderId;

    @BeforeEach
    void setUp() {
        customer = saveUser("chat-customer@example.com", "+77002220001", "Заказчик", UserRole.CUSTOMER);
        brigade = saveUser("chat-brigade@example.com", "+77002220002", "Бригада", UserRole.BRIGADE);
        User admin = saveUser("chat-admin@example.com", "+77002220003", "Админ", UserRole.ADMIN);
        User stranger = saveUser("chat-stranger@example.com", "+77002220004", "Чужой", UserRole.CUSTOMER);
        customerToken = token(customer);
        brigadeToken = token(brigade);
        adminToken = token(admin);
        strangerToken = token(stranger);

        orderId = orderRepository
                .save(Order.builder()
                        .customer(customer)
                        .brigade(brigade)
                        .title("Ремонт кухни")
                        .address("Абая 1")
                        .city("Алматы")
                        .totalAmount(100_000L)
                        .status(OrderStatus.IN_PROGRESS)
                        .build())
                .getId();

        when(storageService.getPresignedUrl(anyString(), anyString(), anyInt()))
                .thenReturn("https://signed.example/photo.jpg");
    }

    private User saveUser(String email, String phone, String name, UserRole role) {
        return userRepository.save(User.builder()
                .email(email)
                .passwordHash("hash")
                .phone(phone)
                .fullName(name)
                .role(role)
                .build());
    }

    private String token(User u) {
        return "Bearer "
                + jwtService.generateAccessToken(
                        u.getId(), u.getEmail(), u.getRole().name());
    }

    private String chat() {
        return "/api/v1/orders/" + orderId + "/chat";
    }

    private MockMultipartHttpServletRequestBuilder send(String token, String text, String key) {
        MockMultipartHttpServletRequestBuilder b = multipart(chat() + "/messages");
        if (text != null) {
            b.param("text", text);
        }
        return (MockMultipartHttpServletRequestBuilder)
                b.header(HttpHeaders.AUTHORIZATION, token).header("Idempotency-Key", key);
    }

    private int messageCount() {
        Integer n = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_messages", Integer.class);
        return n == null ? 0 : n;
    }

    @Test
    void textMessageIsVisibleToTheOtherSide() throws Exception {
        mockMvc.perform(send(customerToken, "Когда приедете?", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.text").value("Когда приедете?"))
                .andExpect(jsonPath("$.data.mine").value(true))
                .andExpect(jsonPath("$.data.senderRole").value("CUSTOMER"));

        mockMvc.perform(get(chat() + "/messages").header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].text").value("Когда приедете?"))
                .andExpect(jsonPath("$.data.items[0].mine").value(false))
                .andExpect(jsonPath("$.data.items[0].senderName").value("Заказчик"))
                .andExpect(jsonPath("$.data.hasMore").value(false));
    }

    @Test
    void photoMessageReturnsPresignedUrlOnly() throws Exception {
        MockMultipartFile photo = new MockMultipartFile("files", "a.jpg", "image/jpeg", new byte[] {1, 2, 3});

        mockMvc.perform(send(brigadeToken, "Стяжка", UUID.randomUUID().toString())
                        .file(photo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attachments.length()").value(1))
                .andExpect(jsonPath("$.data.attachments[0].url").value("https://signed.example/photo.jpg"))
                .andExpect(jsonPath("$.data.attachments[0].contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.data.attachments[0].sizeBytes").value(3))
                .andExpect(jsonPath("$.data.attachments[0].objectKey").doesNotExist());

        mockMvc.perform(get(chat() + "/messages").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(jsonPath("$.data.items[0].attachments[0].url").value("https://signed.example/photo.jpg"));
    }

    @Test
    void retryWithSameIdempotencyKeyDoesNotDuplicate() throws Exception {
        String key = UUID.randomUUID().toString();

        mockMvc.perform(send(customerToken, "Один раз", key)).andExpect(status().isOk());
        mockMvc.perform(send(customerToken, "Один раз", key)).andExpect(status().isOk());

        assertEquals(1, messageCount());
    }

    @Test
    void strangerGets403AndAdminCanReadButNotWrite() throws Exception {
        mockMvc.perform(get(chat() + "/messages").header(HttpHeaders.AUTHORIZATION, strangerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(send(strangerToken, "hi", UUID.randomUUID().toString())).andExpect(status().isForbidden());

        mockMvc.perform(get(chat() + "/messages").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(send(adminToken, "hi", UUID.randomUUID().toString())).andExpect(status().isForbidden());
        mockMvc.perform(get(chat()).header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(jsonPath("$.data.canWrite").value(false))
                .andExpect(jsonPath("$.data.unreadCount").value(0));
        assertEquals(0, messageCount());
    }

    @Test
    void noBrigadeAndCancelledOrderErrors() throws Exception {
        jdbcTemplate.update("UPDATE orders SET status = 'CANCELLED' WHERE id = ?", orderId);
        mockMvc.perform(send(customerToken, "hi", UUID.randomUUID().toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHAT_002"));
        mockMvc.perform(get(chat() + "/messages").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk());

        jdbcTemplate.update("UPDATE orders SET brigade_id = NULL, status = 'PUBLISHED' WHERE id = ?", orderId);
        mockMvc.perform(get(chat()).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(false));
        mockMvc.perform(get(chat() + "/messages").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHAT_001"));
    }

    @Test
    void emptyMessageIsBadRequest() throws Exception {
        mockMvc.perform(send(customerToken, "  ", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CHAT_003"));
    }

    @Test
    void unreadCountersAndNotificationFlow() throws Exception {
        mockMvc.perform(send(customerToken, "1", UUID.randomUUID().toString())).andExpect(status().isOk());
        mockMvc.perform(send(customerToken, "2", UUID.randomUUID().toString())).andExpect(status().isOk());

        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND type = 'CHAT'",
                        Integer.class,
                        brigade.getId()),
                "one unread notification per conversation");

        mockMvc.perform(get(chat()).header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(jsonPath("$.data.available").value(true))
                .andExpect(jsonPath("$.data.unreadCount").value(2))
                .andExpect(jsonPath("$.data.counterpart.role").value("CUSTOMER"));
        mockMvc.perform(get(chat()).header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(jsonPath("$.data.unreadCount").value(0));

        // "My orders" badge: one aggregated query, brigade sees 2, customer sees 0
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].unreadMessages").value(2));
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(jsonPath("$.data.items[0].unreadMessages").value(0));

        mockMvc.perform(post(chat() + "/read").header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(status().isOk());
        mockMvc.perform(get(chat()).header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(jsonPath("$.data.unreadCount").value(0));
        mockMvc.perform(get("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(jsonPath("$.data.items[0].unreadMessages").value(0));
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND type = 'CHAT' AND is_read = false",
                        Integer.class,
                        brigade.getId()));

        // after "read" a new message notifies again
        mockMvc.perform(send(customerToken, "3", UUID.randomUUID().toString())).andExpect(status().isOk());
        assertEquals(
                2,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND type = 'CHAT'",
                        Integer.class,
                        brigade.getId()));
        mockMvc.perform(get(chat()).header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andExpect(jsonPath("$.data.unreadCount").value(1));
    }

    @Test
    void pollingWithAfterCursorReturnsOnlyNewMessages() throws Exception {
        mockMvc.perform(send(customerToken, "first", UUID.randomUUID().toString()))
                .andExpect(status().isOk());
        String body = mockMvc.perform(get(chat() + "/messages").header(HttpHeaders.AUTHORIZATION, brigadeToken))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String firstId = com.jayway.jsonpath.JsonPath.read(body, "$.data.items[0].id");
        Thread.sleep(5);
        mockMvc.perform(send(brigadeToken, "second", UUID.randomUUID().toString()))
                .andExpect(status().isOk());

        mockMvc.perform(get(chat() + "/messages")
                        .param("after", firstId)
                        .header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].text").value("second"))
                .andExpect(jsonPath("$.data.hasMore").value(false));
        mockMvc.perform(get(chat() + "/messages")
                        .param("before", UUID.randomUUID().toString())
                        .header(HttpHeaders.AUTHORIZATION, customerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CHAT_003"));
    }

    @Test
    void parallelSendsGetStrictlyDistinctCreatedAt() throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            java.util.List<java.util.concurrent.Future<?>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < 12; i++) {
                String token = i % 2 == 0 ? customerToken : brigadeToken;
                String text = "m" + i;
                futures.add(pool.submit(() -> {
                    mockMvc.perform(send(token, text, UUID.randomUUID().toString()))
                            .andExpect(status().isOk());
                    return null;
                }));
            }
            for (java.util.concurrent.Future<?> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdown();
        }

        Integer distinct = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT created_at) FROM order_messages WHERE order_id = ?", Integer.class, orderId);
        assertEquals(12, distinct);
    }
}
