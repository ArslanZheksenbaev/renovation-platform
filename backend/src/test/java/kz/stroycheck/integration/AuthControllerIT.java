package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import kz.stroycheck.dto.LoginRequest;
import kz.stroycheck.dto.RegisterRequest;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
public class AuthControllerIT extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
    }

    @Test
    void register_Success() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "integration@example.com",
                "+77001234567",
                "Password123!",
                UserRole.CUSTOMER,
                "Integration User",
                "Almaty");

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.user.id").exists())
                .andExpect(jsonPath("$.data.user.email").value("integration@example.com"));

        assertTrue(userRepository.existsByEmail("integration@example.com"));
    }

    @Test
    void register_FailsOnDuplicateEmail() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "duplicate@example.com",
                "+77001234567",
                "Password123!",
                UserRole.CUSTOMER,
                "Integration User",
                "Almaty");

        // First registration
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        // Second registration
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").exists());
    }

    @Test
    void register_FailsOnValidationError() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "invalid-email",
                "123", // invalid phone
                "pwd", // too short
                UserRole.CUSTOMER,
                "", // empty name
                "Almaty");

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GENERAL_004"))
                .andExpect(jsonPath("$.details").exists());
    }

    @Test
    void login_Success() throws Exception {
        RegisterRequest registerRequest = new RegisterRequest(
                "login@example.com", "+77001234567", "Password123!", UserRole.CUSTOMER, "Integration User", "Almaty");

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerRequest)))
                .andExpect(status().isCreated());

        LoginRequest loginRequest = new LoginRequest("login@example.com", "Password123!");

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").exists());
    }

    @Test
    void login_FailsOnWrongPassword() throws Exception {
        RegisterRequest registerRequest = new RegisterRequest(
                "wrongpwd@example.com",
                "+77001234567",
                "Password123!",
                UserRole.CUSTOMER,
                "Integration User",
                "Almaty");

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerRequest)))
                .andExpect(status().isCreated());

        LoginRequest loginRequest = new LoginRequest("wrongpwd@example.com", "WrongPassword!");

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_001"));
    }
}
