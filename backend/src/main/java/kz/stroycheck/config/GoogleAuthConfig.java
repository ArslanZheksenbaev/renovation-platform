package kz.stroycheck.config;

import java.time.Duration;
import kz.stroycheck.service.google.GoogleIdTokenVerifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestTemplate;

/**
 * Verification of Google ID tokens (TZ-5): the signature is checked against Google's public keys (JWKS,
 * cached by the decoder), issuer, audience and expiry by the validators.
 */
@Configuration
public class GoogleAuthConfig {

    static final String JWK_SET_URI = "https://www.googleapis.com/oauth2/v3/certs";

    @Bean
    @ConditionalOnProperty(name = "stroycheck.auth.google.provider", havingValue = "google", matchIfMissing = true)
    public GoogleIdTokenVerifier googleIdTokenVerifier(GoogleAuthProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(5));
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(JWK_SET_URI)
                .restOperations(new RestTemplate(factory))
                .build();
        decoder.setJwtValidator(GoogleIdTokenVerifier.validator(properties.getClientId()));
        return new GoogleIdTokenVerifier(decoder);
    }
}
