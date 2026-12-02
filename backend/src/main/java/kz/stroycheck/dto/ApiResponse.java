package kz.stroycheck.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Standard API response wrapper.
 *
 * @param data    response payload
 * @param message human-readable message
 * @param success whether the operation succeeded
 * @param <T>     payload type
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(T data, String message, boolean success) {
    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(data, null, true);
    }

    public static <T> ApiResponse<T> success(T data, String message) {
        return new ApiResponse<>(data, message, true);
    }

    public static <T> ApiResponse<T> error(String message) {
        return new ApiResponse<>(null, message, false);
    }
}
