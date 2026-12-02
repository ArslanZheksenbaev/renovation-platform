package kz.stroycheck.service.google;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Set;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;

/**
 * Verifies a Google ID token: signature (through the decoder), issuer, audience, expiry, nonce.
 */
@Slf4j
public class GoogleIdTokenVerifier {

    private static final Set<String> ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

    private final JwtDecoder decoder;

    public GoogleIdTokenVerifier(JwtDecoder decoder) {
        this.decoder = decoder;
    }

    /** Validators for iss, aud and exp; the decoder verifies the signature itself. */
    public static OAuth2TokenValidator<Jwt> validator(String clientId) {
        return new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                new JwtClaimValidator<Object>("iss", iss -> iss != null && ISSUERS.contains(iss.toString())),
                new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(clientId)));
    }

    /**
     * @param expectedNonce nonce to match; null skips the check
     * @throws BusinessException AUTH_GOOGLE_FAILED if the token is invalid
     */
    public GoogleIdentity verify(String idToken, String expectedNonce) {
        Jwt jwt;
        try {
            jwt = decoder.decode(idToken);
        } catch (JwtException e) {
            log.warn("Google ID token rejected: {}", e.getMessage());
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_FAILED);
        }

        if (expectedNonce != null) {
            String nonce = jwt.getClaimAsString("nonce");
            if (nonce == null || !constantTimeEquals(nonce, expectedNonce)) {
                log.warn("Google ID token rejected: nonce mismatch");
                throw new BusinessException(ErrorCode.AUTH_GOOGLE_FAILED);
            }
        }

        String subject = jwt.getSubject();
        String email = jwt.getClaimAsString("email");
        if (subject == null || subject.isBlank() || email == null || email.isBlank()) {
            log.warn("Google ID token rejected: no sub or email");
            throw new BusinessException(ErrorCode.AUTH_GOOGLE_FAILED);
        }
        return new GoogleIdentity(subject, email, isTrue(jwt.getClaim("email_verified")), jwt.getClaimAsString("name"));
    }

    private static boolean isTrue(Object claim) {
        return Boolean.TRUE.equals(claim) || (claim instanceof String s && "true".equalsIgnoreCase(s));
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
