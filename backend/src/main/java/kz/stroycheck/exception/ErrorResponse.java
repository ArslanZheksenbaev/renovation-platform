package kz.stroycheck.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Standard error response returned by the API on failures.
 *
 * @param timestamp when the error occurred
 * @param status    HTTP status code
 * @param code      application-specific error code
 * @param message   human-readable error message
 * @param details   additional error details (field-level validation errors, etc.)
 * @param traceId   request trace ID for debugging
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(
        OffsetDateTime timestamp,
        int status,
        String code,
        String message,
        Map<String, String> details,
        String traceId) {
    public static ErrorResponse of(int status, String code, String message, String traceId) {
        return new ErrorResponse(OffsetDateTime.now(), status, code, message, null, traceId);
    }

    public static ErrorResponse of(
            int status, String code, String message, Map<String, String> details, String traceId) {
        return new ErrorResponse(OffsetDateTime.now(), status, code, message, details, traceId);
    }
}
