package kz.stroycheck.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Utility for hashing refresh tokens using SHA-256.
 * <p>
 * Unlike bcrypt, SHA-256 is deterministic and fast — suitable for
 * refresh tokens which are already high-entropy random strings.
 * This allows indexed lookup in the database instead of brute-force scanning.
 * </p>
 */
public final class TokenHashUtil {

    private TokenHashUtil() {
        // utility class
    }

    /**
     * Compute SHA-256 hex digest of the given token string.
     *
     * @param rawToken the plaintext token
     * @return lowercase hex-encoded SHA-256 hash
     */
    public static String sha256Hex(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is guaranteed to be available in every JVM
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
