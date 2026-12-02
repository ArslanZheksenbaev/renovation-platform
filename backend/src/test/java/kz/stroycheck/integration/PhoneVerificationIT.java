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
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kz.stroycheck.dto.RegisterRequest;
import kz.stroycheck.entity.UserRole;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.util.StreamUtils;

/** Phone confirmation and change (TZ-6). The SMS stub is a mock: the code is taken from its arguments. */
@AutoConfigureMockMvc
@TestPropertySource(
        properties = {
            "stroycheck.auth.google.enabled=true",
            "stroycheck.auth.google.provider=stub",
            "stroycheck.auth.google.client-id=test-client",
            "stroycheck.auth.google.redirect-uris=http://localhost:3000/auth/google/callback"
        })
class PhoneVerificationIT extends BaseIntegrationTest {

    private static final String REDIRECT = "http://localhost:3000/auth/google/callback";
    private static final String BASE = "/api/v1/users/me/phone";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, Object body, String token)
            throws Exception {
        builder = builder.contentType(MediaType.APPLICATION_JSON)
                .header(
                        "X-Forwarded-For",
                        "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "."
                                + (int) (Math.random() * 250))
                .content(objectMapper.writeValueAsString(body));
        return token == null ? builder : builder.header("Authorization", "Bearer " + token);
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return objectMapper.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private String registerAndGetToken(String email, String phone) throws Exception {
        RegisterRequest request =
                new RegisterRequest(email, phone, "Password123!", UserRole.CUSTOMER, "Ivan Petrov", "Almaty");
        JsonNode response = body(mockMvc.perform(json(post("/api/v1/auth/register"), request, null))
                .andExpect(status().isCreated()));
        return response.at("/data/accessToken").asText();
    }

    private String googleSignUpAndGetToken(String email, String phone) throws Exception {
        Map<String, String> code = Map.of(
                "code",
                "stub:" + email + ":Ivan Petrov",
                "codeVerifier",
                "verifier",
                "redirectUri",
                REDIRECT,
                "nonce",
                "nonce");
        String ticket = body(mockMvc.perform(json(post("/api/v1/auth/google"), code, null))
                        .andExpect(status().isOk()))
                .at("/data/signupTicket")
                .asText();
        Map<String, Object> complete = Map.of(
                "signupTicket",
                ticket,
                "role",
                "CUSTOMER",
                "phone",
                phone,
                "fullName",
                "Ivan Petrov",
                "city",
                "Almaty",
                "acceptTerms",
                true);
        return body(mockMvc.perform(json(post("/api/v1/auth/google/complete"), complete, null))
                        .andExpect(status().isCreated()))
                .at("/data/accessToken")
                .asText();
    }

    private MockHttpServletRequestBuilder req(String path, Object body, String token) throws Exception {
        return json(post(path), body, token);
    }

    /** The last SMS code sent to the number. */
    private String lastSmsCode(String phone) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(smsService, atLeastOnce()).sendVerificationCode(eq(phone), code.capture());
        return code.getAllValues().get(code.getAllValues().size() - 1);
    }

    private static final Pattern SIX_DIGITS = Pattern.compile("(\\d{6})");

    /** The six-digit code from the last email that contains one, sent to the address. */
    private String lastEmailCode(String email) {
        ArgumentCaptor<String> bodies = ArgumentCaptor.forClass(String.class);
        verify(emailService, atLeastOnce()).sendEmail(eq(email), anyString(), bodies.capture());
        for (int i = bodies.getAllValues().size() - 1; i >= 0; i--) {
            Matcher m = SIX_DIGITS.matcher(bodies.getAllValues().get(i));
            if (m.find()) {
                return m.group(1);
            }
        }
        throw new AssertionError("no email with a code");
    }

    private void expectPhone(String token, String phone, boolean verified) throws Exception {
        mockMvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phone").value(phone))
                .andExpect(jsonPath("$.data.isPhoneVerified").value(verified));
    }

    @Test
    void verify_flow_confirmsPhone() throws Exception {
        String phone = "+77011110001";
        String token = registerAndGetToken("verify@example.com", phone);

        mockMvc.perform(get(BASE).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verified").value(false))
                .andExpect(jsonPath("$.data.passwordRequired").value(true))
                .andExpect(jsonPath("$.data.canChangeAt").doesNotExist());
        expectPhone(token, phone, false);

        JsonNode sent = body(mockMvc.perform(req(BASE + "/verify", Map.of(), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phoneMasked").value("+7 *** *** 00 01"))
                .andExpect(jsonPath("$.data.emailCodeRequired").value(false)));
        String id = sent.at("/data/verificationId").asText();
        String code = lastSmsCode(phone);

        String wrong = code.equals("000000") ? "111111" : "000000";
        mockMvc.perform(req(BASE + "/verify/confirm", Map.of("verificationId", id, "code", wrong), token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SMS_002"));
        // the failed attempt is kept (committed), the right code still works
        mockMvc.perform(req(BASE + "/verify/confirm", Map.of("verificationId", id, "code", code), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verified").value(true))
                .andExpect(jsonPath("$.data.verifiedAt").exists());
        expectPhone(token, phone, true);

        mockMvc.perform(req(BASE + "/verify", Map.of(), token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PHONE_002"));
    }

    @Test
    void verify_attemptsAreCommitted() throws Exception {
        String token = registerAndGetToken("attempts@example.com", "+77011110002");
        String id = body(mockMvc.perform(req(BASE + "/verify", Map.of(), token)))
                .at("/data/verificationId")
                .asText();
        String code = lastSmsCode("+77011110002");
        String wrong = code.equals("000000") ? "111111" : "000000";

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(req(BASE + "/verify/confirm", Map.of("verificationId", id, "code", wrong), token))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(req(BASE + "/verify/confirm", Map.of("verificationId", id, "code", code), token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SMS_003"));
    }

    @Test
    void verify_foreignVerificationId_notFound() throws Exception {
        String owner = registerAndGetToken("owner@example.com", "+77011110003");
        String stranger = registerAndGetToken("stranger@example.com", "+77011110004");
        String id = body(mockMvc.perform(req(BASE + "/verify", Map.of(), owner)))
                .at("/data/verificationId")
                .asText();
        String code = lastSmsCode("+77011110003");

        mockMvc.perform(req(BASE + "/verify/confirm", Map.of("verificationId", id, "code", code), stranger))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PHONE_004"));
    }

    @Test
    void unauthenticated_isRejected() throws Exception {
        mockMvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    }

    @Test
    void change_withPassword_cooldown_andSignatureCodesExpire() throws Exception {
        String oldPhone = "+77011110010";
        String newPhone = "+77011110011";
        String token = registerAndGetToken("change@example.com", oldPhone);
        UUID userId =
                jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = 'change@example.com'", UUID.class);
        insertUnusedSignatureCode(userId, oldPhone);

        mockMvc.perform(req(BASE + "/change", Map.of("newPhone", newPhone, "password", "Wrong123!"), token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PHONE_005"));
        mockMvc.perform(req(BASE + "/change", Map.of("newPhone", oldPhone, "password", "Password123!"), token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PHONE_001"));
        mockMvc.perform(req(BASE + "/change", Map.of("newPhone", "123", "password", "Password123!"), token))
                .andExpect(status().isBadRequest());

        JsonNode sent = body(
                mockMvc.perform(req(BASE + "/change", Map.of("newPhone", newPhone, "password", "Password123!"), token))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.phoneMasked").value("+7 *** *** 00 11"))
                        .andExpect(jsonPath("$.data.emailCodeRequired").value(false)));
        String id = sent.at("/data/verificationId").asText();
        // nothing changes before the confirmation
        expectPhone(token, oldPhone, false);

        mockMvc.perform(req(
                        BASE + "/change/confirm", Map.of("verificationId", id, "code", lastSmsCode(newPhone)), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phone").value(newPhone))
                .andExpect(jsonPath("$.data.verified").value(true))
                .andExpect(jsonPath("$.data.canChangeAt").exists());
        expectPhone(token, newPhone, true);

        Boolean stillValid = jdbcTemplate.queryForObject(
                "SELECT expires_at > NOW() + INTERVAL '1 minute' FROM sms_verifications WHERE user_id = ?",
                Boolean.class,
                userId);
        assertEquals(Boolean.FALSE, stillValid, "the signature code sent to the old number must expire");
        verify(emailService, atLeastOnce())
                .sendEmail(
                        eq("change@example.com"),
                        anyString(),
                        org.mockito.ArgumentMatchers.contains("+7 *** *** 00 11"));

        // the new phone is confirmed, so a repeated change is blocked for 30 days
        mockMvc.perform(req(BASE + "/change", Map.of("newPhone", "+77011110012", "password", "Password123!"), token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PHONE_003"));
        // and the old number is free again
        mockMvc.perform(get(BASE).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.canChangeAt").exists());
    }

    @Test
    void change_toTakenPhone_rejected() throws Exception {
        registerAndGetToken("busy@example.com", "+77011110020");
        String token = registerAndGetToken("wants@example.com", "+77011110021");

        mockMvc.perform(req(BASE + "/change", Map.of("newPhone", "+77011110020", "password", "Password123!"), token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_006"));
    }

    @Test
    void change_googleAccount_needsEmailCode() throws Exception {
        String email = "g.user@gmail.com";
        String oldPhone = "+77011110030";
        String newPhone = "+77011110031";
        String token = googleSignUpAndGetToken(email, oldPhone);

        mockMvc.perform(get(BASE).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.passwordRequired").value(false));

        JsonNode sent = body(mockMvc.perform(req(BASE + "/change", Map.of("newPhone", newPhone), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.emailCodeRequired").value(true)));
        String id = sent.at("/data/verificationId").asText();
        String smsCode = lastSmsCode(newPhone);
        String emailCode = lastEmailCode(email);

        mockMvc.perform(req(BASE + "/change/confirm", Map.of("verificationId", id, "code", smsCode), token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PHONE_005"));
        String wrong = emailCode.equals("000000") ? "111111" : "000000";
        mockMvc.perform(req(
                        BASE + "/change/confirm",
                        Map.of("verificationId", id, "code", smsCode, "emailCode", wrong),
                        token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SMS_002"));
        mockMvc.perform(req(
                        BASE + "/change/confirm",
                        Map.of("verificationId", id, "code", smsCode, "emailCode", emailCode),
                        token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phone").value(newPhone));
        expectPhone(token, newPhone, true);
    }

    @Test
    void migration_confirmsPhonesOfUsersWhoSignedBySms() throws Exception {
        registerAndGetToken("signed@example.com", "+77011110040");
        registerAndGetToken("signedold@example.com", "+77011110041");
        registerAndGetToken("never@example.com", "+77011110042");
        UUID signed =
                jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = 'signed@example.com'", UUID.class);
        UUID signedOld =
                jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = 'signedold@example.com'", UUID.class);
        insertSignedCode(signed, "+77011110040");
        insertSignedCode(signedOld, "+77011110099"); // signed on a number that is not the current one

        jdbcTemplate.execute(migrationUpdate());

        assertNotNull(phoneVerifiedAt("signed@example.com"));
        assertNull(phoneVerifiedAt("signedold@example.com"));
        assertNull(phoneVerifiedAt("never@example.com"));
    }

    private Object phoneVerifiedAt(String email) {
        return jdbcTemplate.queryForObject("SELECT phone_verified_at FROM users WHERE email = ?", Object.class, email);
    }

    /** The data-fix statement of V23, taken from the real migration file. */
    private String migrationUpdate() throws Exception {
        String sql = StreamUtils.copyToString(
                new ClassPathResource("db/migration/V23__phone_verification.sql").getInputStream(),
                StandardCharsets.UTF_8);
        return sql.substring(sql.indexOf("UPDATE users"));
    }

    private void insertUnusedSignatureCode(UUID userId, String phone) {
        insertSmsVerification(userId, phone, "NOW() + INTERVAL '5 minutes'", "NULL");
    }

    private void insertSignedCode(UUID userId, String phone) {
        insertSmsVerification(userId, phone, "NOW() + INTERVAL '5 minutes'", "NOW()");
    }

    /** The contract is not needed here: foreign keys are switched off for this one statement batch. */
    private void insertSmsVerification(UUID userId, String phone, String expiresAt, String verifiedAt) {
        jdbcTemplate.execute("SET session_replication_role = replica; "
                + "INSERT INTO sms_verifications (contract_id, user_id, phone, code_hash, expires_at, verified_at) VALUES ('"
                + UUID.randomUUID() + "', '" + userId + "', '" + phone + "', 'x', " + expiresAt + ", " + verifiedAt
                + "); SET session_replication_role = DEFAULT");
    }
}
