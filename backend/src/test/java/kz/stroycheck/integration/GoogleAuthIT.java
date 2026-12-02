package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.dto.LoginRequest;
import kz.stroycheck.dto.RegisterRequest;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Sign-in with Google on the stub provider (TZ-5). */
@AutoConfigureMockMvc
@TestPropertySource(
        properties = {
            "stroycheck.auth.google.enabled=true",
            "stroycheck.auth.google.provider=stub",
            "stroycheck.auth.google.client-id=test-client",
            "stroycheck.auth.google.redirect-uris=http://localhost:3000/auth/google/callback"
        })
class GoogleAuthIT extends BaseIntegrationTest {

    private static final String REDIRECT = "http://localhost:3000/auth/google/callback";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    /** Every request comes from its own IP, so rate limits shared through Redis do not interfere. */
    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, Object body) throws Exception {
        return builder.contentType(MediaType.APPLICATION_JSON)
                .header(
                        "X-Forwarded-For",
                        "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "."
                                + (int) (Math.random() * 250))
                .content(objectMapper.writeValueAsString(body));
    }

    private JsonNode body(org.springframework.test.web.servlet.ResultActions actions) throws Exception {
        return objectMapper.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private Map<String, String> googleCode(String email, String name) {
        return Map.of(
                "code",
                "stub:" + email + (name == null ? "" : ":" + name),
                "codeVerifier",
                "verifier",
                "redirectUri",
                REDIRECT,
                "nonce",
                "nonce");
    }

    private JsonNode googleSignIn(String email, String name) throws Exception {
        return body(mockMvc.perform(json(post("/api/v1/auth/google"), googleCode(email, name)))
                .andExpect(status().isOk()));
    }

    private Map<String, Object> completeBody(String ticket, String phone, String role) {
        return Map.of(
                "signupTicket",
                ticket,
                "role",
                role,
                "phone",
                phone,
                "fullName",
                "Ivan Petrov",
                "city",
                "Almaty",
                "acceptTerms",
                true);
    }

    private JsonNode register(String email, String phone) throws Exception {
        RegisterRequest request =
                new RegisterRequest(email, phone, "Password123!", UserRole.CUSTOMER, "Ivan Petrov", "Almaty");
        return body(
                mockMvc.perform(json(post("/api/v1/auth/register"), request)).andExpect(status().isCreated()));
    }

    @Test
    void providers_ArePublic() throws Exception {
        mockMvc.perform(get("/api/v1/auth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.google.enabled").value(true))
                .andExpect(jsonPath("$.data.google.clientId").value("test-client"))
                .andExpect(jsonPath("$.data.google.mode").value("stub"));
    }

    @Test
    void signUp_Complete_Me_PasswordLoginFails() throws Exception {
        JsonNode first = googleSignIn("new.user@gmail.com", "Ivan Petrov");
        assertEquals("PROFILE_REQUIRED", first.at("/data/status").asText());
        assertEquals("new.user@gmail.com", first.at("/data/prefill/email").asText());
        assertEquals("Ivan Petrov", first.at("/data/prefill/fullName").asText());
        String ticket = first.at("/data/signupTicket").asText();

        // phone of a profile that does not pass validation does not consume the ticket
        mockMvc.perform(json(post("/api/v1/auth/google/complete"), completeBody(ticket, "123", "BRIGADE")))
                .andExpect(status().isBadRequest());

        JsonNode done = body(mockMvc.perform(
                        json(post("/api/v1/auth/google/complete"), completeBody(ticket, "+77001112233", "BRIGADE")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.user.email").value("new.user@gmail.com"))
                .andExpect(jsonPath("$.data.user.isEmailVerified").value(true))
                .andExpect(jsonPath("$.data.user.hasPassword").value(false))
                .andExpect(jsonPath("$.data.user.googleLinked").value(true)));
        String accessToken = done.at("/data/accessToken").asText();

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("new.user@gmail.com"))
                .andExpect(jsonPath("$.data.hasPassword").value(false))
                .andExpect(jsonPath("$.data.googleLinked").value(true));

        // the ticket is one-time
        mockMvc.perform(json(post("/api/v1/auth/google/complete"), completeBody(ticket, "+77001112244", "BRIGADE")))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("AUTH_014"));

        // an account without a password cannot sign in by password
        mockMvc.perform(json(post("/api/v1/auth/login"), new LoginRequest("new.user@gmail.com", "Password123!")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_001"));

        // the next Google sign-in opens the app right away
        JsonNode again = googleSignIn("New.User@gmail.com", null);
        assertEquals("AUTHENTICATED", again.at("/data/status").asText());
        assertEquals("new.user@gmail.com", again.at("/data/user/email").asText());

        // the only way to sign in cannot be unlinked
        mockMvc.perform(delete("/api/v1/auth/google/link").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AUTH_015"));
    }

    @Test
    void complete_PhoneTaken_KeepsTicket() throws Exception {
        register("taken@example.com", "+77005550000");
        String ticket = googleSignIn("phone.taken@gmail.com", "Ivan")
                .at("/data/signupTicket")
                .asText();

        mockMvc.perform(json(post("/api/v1/auth/google/complete"), completeBody(ticket, "+77005550000", "CUSTOMER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_006"));

        mockMvc.perform(json(post("/api/v1/auth/google/complete"), completeBody(ticket, "+77005550001", "CUSTOMER")))
                .andExpect(status().isCreated());
    }

    @Test
    void complete_RejectsDeclinedTerms() throws Exception {
        String ticket =
                googleSignIn("terms@gmail.com", "Ivan").at("/data/signupTicket").asText();
        Map<String, Object> body = new java.util.HashMap<>(completeBody(ticket, "+77005550002", "CUSTOMER"));
        body.put("acceptTerms", false);

        mockMvc.perform(json(post("/api/v1/auth/google/complete"), body)).andExpect(status().isBadRequest());
    }

    @Test
    void autoLink_UnverifiedAccount_DropsPasswordAndRevokesSessions() throws Exception {
        JsonNode registered = register("Auto.Link@example.com", "+77006660000");
        String oldRefresh = registered.at("/data/refreshToken").asText();

        JsonNode result = googleSignIn("auto.link@example.com", "Ivan");

        assertEquals("AUTHENTICATED", result.at("/data/status").asText());
        assertEquals(true, result.at("/data/profileReviewRequired").asBoolean());
        assertEquals(
                registered.at("/data/user/id").asText(),
                result.at("/data/user/id").asText());
        assertEquals(true, result.at("/data/user/isEmailVerified").asBoolean());
        assertEquals(false, result.at("/data/user/hasPassword").asBoolean());
        assertEquals(true, result.at("/data/user/googleLinked").asBoolean());
        verify(emailService, atLeastOnce()).sendEmail(eq("Auto.Link@example.com"), anyString(), anyString());

        mockMvc.perform(json(post("/api/v1/auth/login"), new LoginRequest("Auto.Link@example.com", "Password123!")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_001"));
        mockMvc.perform(json(post("/api/v1/auth/refresh"), Map.of("refreshToken", oldRefresh)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_004"));
    }

    @Test
    void autoLink_VerifiedAccount_KeepsPassword() throws Exception {
        register("verified@example.com", "+77007770000");
        jdbcTemplate.update("UPDATE users SET is_email_verified = true WHERE email = 'verified@example.com'");

        JsonNode result = googleSignIn("verified@example.com", null);

        assertEquals("AUTHENTICATED", result.at("/data/status").asText());
        assertEquals(false, result.at("/data/profileReviewRequired").asBoolean());
        assertEquals(true, result.at("/data/user/hasPassword").asBoolean());
        mockMvc.perform(json(post("/api/v1/auth/login"), new LoginRequest("verified@example.com", "Password123!")))
                .andExpect(status().isOk());
    }

    @Test
    void autoLink_AdminIsRejected() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO users (id, email, phone, password_hash, role, full_name, is_active, is_email_verified)"
                        + " VALUES (?, 'admin.google@example.com', '+77009990000', 'x', 'ADMIN', 'Admin', true, true)",
                UUID.randomUUID());

        mockMvc.perform(json(post("/api/v1/auth/google"), googleCode("admin.google@example.com", null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_011"));
    }

    @Test
    void linkAndUnlinkFromProfile() throws Exception {
        JsonNode registered = register("profile@example.com", "+77008880000");
        String auth = "Bearer " + registered.at("/data/accessToken").asText();

        mockMvc.perform(get("/api/v1/auth/google/status").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.linked").value(false))
                .andExpect(jsonPath("$.data.hasPassword").value(true));

        mockMvc.perform(json(post("/api/v1/auth/google/link"), googleCode("other.mail@gmail.com", null))
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.linked").value(true))
                .andExpect(jsonPath("$.data.email").value("other.mail@gmail.com"));
        assertTrue(userRepository.existsByEmail("profile@example.com"));

        mockMvc.perform(json(post("/api/v1/auth/google/link"), googleCode("third@gmail.com", null))
                        .header("Authorization", auth))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AUTH_012"));

        // Google sign-in now finds the account by the link, not by email
        JsonNode viaLink = googleSignIn("other.mail@gmail.com", null);
        assertEquals("AUTHENTICATED", viaLink.at("/data/status").asText());
        assertEquals(
                registered.at("/data/user/id").asText(),
                viaLink.at("/data/user/id").asText());

        mockMvc.perform(delete("/api/v1/auth/google/link").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.linked").value(false));
    }

    @Test
    void link_GoogleAccountOfAnotherUser() throws Exception {
        String ticket = googleSignIn("owner@gmail.com", "Owner")
                .at("/data/signupTicket")
                .asText();
        mockMvc.perform(json(post("/api/v1/auth/google/complete"), completeBody(ticket, "+77001230000", "CUSTOMER")))
                .andExpect(status().isCreated());
        JsonNode registered = register("someone@example.com", "+77001230001");

        mockMvc.perform(json(post("/api/v1/auth/google/link"), googleCode("owner@gmail.com", null))
                        .header(
                                "Authorization",
                                "Bearer " + registered.at("/data/accessToken").asText()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AUTH_013"));
    }

    @Test
    void statusAndLink_RequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/auth/google/status")).andExpect(status().isUnauthorized());
        mockMvc.perform(json(post("/api/v1/auth/google/link"), googleCode("a@gmail.com", null)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/auth/google/link")).andExpect(status().isUnauthorized());
    }

    @Test
    void unknownRedirectUri() throws Exception {
        Map<String, String> body = new java.util.HashMap<>(googleCode("redirect@gmail.com", null));
        body.put("redirectUri", "http://evil.example/cb");

        mockMvc.perform(json(post("/api/v1/auth/google"), body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_009"));
    }

    @Test
    void invalidCode() throws Exception {
        Map<String, String> body = new java.util.HashMap<>(googleCode("x@gmail.com", null));
        body.put("code", "garbage");

        mockMvc.perform(json(post("/api/v1/auth/google"), body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_008"));
    }
}
