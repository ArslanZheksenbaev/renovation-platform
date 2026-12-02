package kz.stroycheck.util;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Client IP of a request, honouring the first {@code X-Forwarded-For} entry.
 */
public final class ClientIp {

    private ClientIp() {}

    public static String of(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isBlank()) {
            return xForwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
