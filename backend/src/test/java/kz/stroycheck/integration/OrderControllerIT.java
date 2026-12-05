package kz.stroycheck.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import kz.stroycheck.dto.CreateOrderRequest;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
public class OrderControllerIT extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtService jwtService;

    private String customerToken;
    private String brigadeToken;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();

        User customer = User.builder()
                .email("customer@example.com")
                .passwordHash("hash")
                .phone("+77001112255")
                .fullName("Customer")
                .role(UserRole.CUSTOMER)
                .build();
        userRepository.save(customer);

        customerToken = "Bearer "
                + jwtService.generateAccessToken(
                        customer.getId(),
                        customer.getEmail(),
                        customer.getRole().name());

        User brigade = User.builder()
                .email("brigade@example.com")
                .passwordHash("hash")
                .phone("+77001112266")
                .fullName("Brigade")
                .role(UserRole.BRIGADE)
                .build();
        userRepository.save(brigade);

        brigadeToken = "Bearer "
                + jwtService.generateAccessToken(
                        brigade.getId(), brigade.getEmail(), brigade.getRole().name());
    }

    @Test
    void createOrder_SuccessAsCustomer() throws Exception {
        CreateOrderRequest request =
                new CreateOrderRequest("New House", "Build from scratch", "Abay 1", "Almaty", 1000000L, null);

        mockMvc.perform(post("/api/v1/orders")
                        .header(HttpHeaders.AUTHORIZATION, customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").exists())
                .andExpect(jsonPath("$.data.title").value("New House"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
    }

    @Test
    void createOrder_FailsAsBrigade() throws Exception {
        CreateOrderRequest request =
                new CreateOrderRequest("New House", "Build from scratch", "Abay 1", "Almaty", 1000000L, null);

        mockMvc.perform(post("/api/v1/orders")
                        .header(HttpHeaders.AUTHORIZATION, brigadeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    void createOrder_FailsWithoutAuth() throws Exception {
        CreateOrderRequest request =
                new CreateOrderRequest("New House", "Build from scratch", "Abay 1", "Almaty", 1000000L, null);

        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());
    }
}
