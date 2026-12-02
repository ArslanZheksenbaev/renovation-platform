package kz.stroycheck.security;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import kz.stroycheck.config.JwtConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        JwtConfig config = new JwtConfig();
        // A dummy base64 encoded secret (at least 256 bits)
        config.setSecret("dGhpcy1pcy1hLXZlcnktc2VjdXJlLWtleS10aGF0LWlzLWF0LWxlYXN0LTI1Ni1iaXRzLWxvbmc=");
        config.setAccessTokenExpiry(3600L); // 1 hour
        jwtService = new JwtService(config);
    }

    @Test
    void generateAccessToken_ShouldCreateValidToken() {
        UUID userId = UUID.randomUUID();
        String token = jwtService.generateAccessToken(userId, "test@test.com", "CUSTOMER");

        assertNotNull(token);
        assertTrue(jwtService.isTokenValid(token));
        assertEquals(userId, jwtService.extractUserId(token));
        assertEquals("test@test.com", jwtService.extractEmail(token));
        assertEquals("CUSTOMER", jwtService.extractRole(token));
        assertFalse(jwtService.isTokenExpired(token));
    }

    @Test
    void isTokenValid_ShouldReturnFalse_ForInvalidToken() {
        assertFalse(jwtService.isTokenValid("invalid.token.here"));
    }

    @Test
    void isTokenExpired_ShouldReturnTrue_ForInvalidToken() {
        // an invalid token throws exception, method catches and we can check behavior
        // wait, isTokenExpired throws exception for malformed, we need to handle that or test expired token
        // Let's create an expired token manually by setting expiry to 0
        JwtConfig config = new JwtConfig();
        config.setSecret("dGhpcy1pcy1hLXZlcnktc2VjdXJlLWtleS10aGF0LWlzLWF0LWxlYXN0LTI1Ni1iaXRzLWxvbmc=");
        config.setAccessTokenExpiry(0L); // expires immediately
        JwtService shortLivedService = new JwtService(config);

        String expiredToken = shortLivedService.generateAccessToken(UUID.randomUUID(), "a@a.com", "ADMIN");

        // Due to fast execution, it might not be expired immediately if Date resolution is same ms,
        // but typically 0 means it expires at 'now'.
        // A better way is to use a negative value:
        config.setAccessTokenExpiry(-10L);
        shortLivedService = new JwtService(config);
        expiredToken = shortLivedService.generateAccessToken(UUID.randomUUID(), "a@a.com", "ADMIN");

        assertTrue(shortLivedService.isTokenExpired(expiredToken));
        assertFalse(shortLivedService.isTokenValid(expiredToken));
    }

    @Test
    void generateRefreshTokenValue_ShouldReturnUUIDString() {
        String refreshToken = jwtService.generateRefreshTokenValue();
        assertNotNull(refreshToken);
        assertTrue(refreshToken.length() > 36); // Two UUIDs concatenated with a dash
    }
}
