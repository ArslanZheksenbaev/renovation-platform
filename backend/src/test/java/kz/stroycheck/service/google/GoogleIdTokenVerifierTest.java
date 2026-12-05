package kz.stroycheck.service.google;

import static org.junit.jupiter.api.Assertions.*;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Date;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/** ID token checks with a test RSA key instead of Google's JWKS. */
class GoogleIdTokenVerifierTest {

    private static final String CLIENT_ID = "client-123.apps.googleusercontent.com";

    private static KeyPair keyPair;
    private static GoogleIdTokenVerifier verifier;

    @BeforeAll
    static void init() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) keyPair.getPublic())
                .build();
        decoder.setJwtValidator(GoogleIdTokenVerifier.validator(CLIENT_ID));
        verifier = new GoogleIdTokenVerifier(decoder);
    }

    private JWTClaimsSet.Builder validClaims() {
        return new JWTClaimsSet.Builder()
                .issuer("https://accounts.google.com")
                .audience(CLIENT_ID)
                .subject("sub-1")
                .claim("email", "Ivan@Gmail.com")
                .claim("email_verified", true)
                .claim("name", "Ivan")
                .claim("nonce", "nonce-1")
                .expirationTime(new Date(System.currentTimeMillis() + 600_000));
    }

    private String sign(JWTClaimsSet claims, KeyPair key) throws JOSEException {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner(key.getPrivate()));
        return jwt.serialize();
    }

    private void assertRejected(String token, String nonce) {
        BusinessException e = assertThrows(BusinessException.class, () -> verifier.verify(token, nonce));
        assertEquals(ErrorCode.AUTH_GOOGLE_FAILED, e.getErrorCode());
    }

    @Test
    void valid_ReturnsIdentity() throws Exception {
        GoogleIdentity identity = verifier.verify(sign(validClaims().build(), keyPair), "nonce-1");

        assertEquals("sub-1", identity.subject());
        assertEquals("Ivan@Gmail.com", identity.email());
        assertTrue(identity.emailVerified());
        assertEquals("Ivan", identity.name());
    }

    @Test
    void bareIssuerIsAccepted() throws Exception {
        String token = sign(validClaims().issuer("accounts.google.com").build(), keyPair);

        assertEquals("sub-1", verifier.verify(token, "nonce-1").subject());
    }

    @Test
    void emailVerifiedAsString() throws Exception {
        String token = sign(validClaims().claim("email_verified", "true").build(), keyPair);

        assertTrue(verifier.verify(token, "nonce-1").emailVerified());
    }

    @Test
    void emailNotVerified_ReportedAsFalse() throws Exception {
        String token = sign(validClaims().claim("email_verified", false).build(), keyPair);

        assertFalse(verifier.verify(token, "nonce-1").emailVerified());
    }

    @Test
    void wrongAudience() throws Exception {
        assertRejected(sign(validClaims().audience("other-client").build(), keyPair), "nonce-1");
    }

    @Test
    void wrongIssuer() throws Exception {
        assertRejected(sign(validClaims().issuer("https://evil.example.com").build(), keyPair), "nonce-1");
    }

    @Test
    void expired() throws Exception {
        String token = sign(
                validClaims()
                        .expirationTime(new Date(System.currentTimeMillis() - 3_600_000))
                        .build(),
                keyPair);

        assertRejected(token, "nonce-1");
    }

    @Test
    void wrongNonce() throws Exception {
        assertRejected(sign(validClaims().build(), keyPair), "another-nonce");
    }

    @Test
    void missingNonceClaim() throws Exception {
        assertRejected(sign(validClaims().claim("nonce", null).build(), keyPair), "nonce-1");
    }

    @Test
    void foreignSignature() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);

        assertRejected(sign(validClaims().build(), generator.generateKeyPair()), "nonce-1");
    }

    @Test
    void garbageToken() {
        assertRejected("not-a-jwt", "nonce-1");
    }
}
