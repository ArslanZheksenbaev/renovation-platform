package kz.stroycheck.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** With the default configuration Google sign-in is off: 404, providers still answer. */
@AutoConfigureMockMvc
class GoogleAuthDisabledIT extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void providers_ShowsDisabledWithoutClientId() throws Exception {
        mockMvc.perform(get("/api/v1/auth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.google.enabled").value(false))
                .andExpect(jsonPath("$.data.google.clientId").doesNotExist());
    }

    @Test
    void google_AnswersNotFound() throws Exception {
        String body = "{\"code\":\"stub:a@b.kz\",\"codeVerifier\":\"v\",\"redirectUri\":\"r\",\"nonce\":\"n\"}";

        mockMvc.perform(post("/api/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AUTH_016"));
    }
}
