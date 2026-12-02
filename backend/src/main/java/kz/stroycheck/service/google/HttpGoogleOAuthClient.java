package kz.stroycheck.service.google;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Duration;
import kz.stroycheck.config.GoogleAuthProperties;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Real Google: exchanges the code at the token endpoint and verifies the returned ID token.
 * Codes and tokens are never logged.
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "stroycheck.auth.google.provider", havingValue = "google", matchIfMissing = true)
public class HttpGoogleOAuthClient implements GoogleOAuthClient {

    static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final GoogleAuthProperties properties;
    private final GoogleIdTokenVerifier verifier;
    private final RestClient restClient;

    @Autowired
    public HttpGoogleOAuthClient(GoogleAuthProperties properties, GoogleIdTokenVerifier verifier) {
        this(properties, verifier, defaultRestClient());
    }

    HttpGoogleOAuthClient(GoogleAuthProperties properties, GoogleIdTokenVerifier verifier, RestClient restClient) {
        this.properties = properties;
        this.verifier = verifier;
        this.restClient = restClient;
    }

    private static RestClient defaultRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT);
        factory.setReadTimeout(TIMEOUT);
        return RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public GoogleIdentity exchange(String code, String codeVerifier, String redirectUri, String expectedNonce) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", properties.getClientId());
        form.add("client_secret", properties.getClientSecret());
        form.add("code", code);
        form.add("code_verifier", codeVerifier);
        form.add("redirect_uri", redirectUri);
        form.add("grant_type", "authorization_code");

        TokenResponse response;
        try {
            response = restClient
                    .post()
                    .uri(TOKEN_URL)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(TokenResponse.class);
        } catch (Exception e) {
            // no details of the request or the response: they may contain the code or tokens
            log.warn("Google token exchange failed: {}", e.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_FAILED);
        }
        if (response == null || response.idToken() == null || response.idToken().isBlank()) {
            log.warn("Google token exchange returned no id_token");
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_FAILED);
        }
        return verifier.verify(response.idToken(), expectedNonce);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TokenResponse(@JsonProperty("id_token") String idToken) {}
}
