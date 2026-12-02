package kz.stroycheck.exception;

import jakarta.validation.ConstraintViolationException;
import java.util.HashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Global exception handler for the REST API.
 * <p>
 * Converts all exceptions to standardized {@link ErrorResponse} objects.
 * Never exposes stack traces in production responses.
 * Logs all errors with traceId from MDC for observability.
 * </p>
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private String getTraceId() {
        return MDC.get("traceId");
    }

    /**
     * Handle business logic exceptions.
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusinessException(BusinessException ex) {
        log.warn("Business error [{}]: {}", ex.getErrorCode().getCode(), ex.getMessage());

        HttpStatus status = resolveHttpStatus(ex);
        ErrorResponse response = ErrorResponse.of(
                status.value(), ex.getErrorCode().getCode(), ex.getMessage(), ex.getDetails(), getTraceId());
        return ResponseEntity.status(status).body(response);
    }

    /**
     * Handle resource not found exceptions with 404.
     */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(ResourceNotFoundException ex) {
        log.warn("Resource not found [{}]: {}", ex.getErrorCode().getCode(), ex.getMessage());

        ErrorResponse response = ErrorResponse.of(
                HttpStatus.NOT_FOUND.value(), ex.getErrorCode().getCode(), ex.getMessage(), getTraceId());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
    }

    /**
     * Handle forbidden exceptions with 403.
     */
    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ErrorResponse> handleForbidden(ForbiddenException ex) {
        log.warn("Access denied [{}]: {}", ex.getErrorCode().getCode(), ex.getMessage());

        ErrorResponse response = ErrorResponse.of(
                HttpStatus.FORBIDDEN.value(), ex.getErrorCode().getCode(), ex.getMessage(), getTraceId());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(response);
    }

    /**
     * Handle Spring Security access denied.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex) {
        // @PreAuthorize on an anonymous request (missing/expired JWT) is an authentication
        // problem: answer 401 so the client refreshes its token, same as the security filter chain
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth instanceof AnonymousAuthenticationToken) {
            ErrorResponse response = ErrorResponse.of(
                    HttpStatus.UNAUTHORIZED.value(),
                    ErrorCode.GENERAL_UNAUTHORIZED.getCode(),
                    ErrorCode.GENERAL_UNAUTHORIZED.getDefaultMessage(),
                    getTraceId());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);
        }

        log.warn("Spring Security access denied: {}", ex.getMessage());

        ErrorResponse response = ErrorResponse.of(
                HttpStatus.FORBIDDEN.value(),
                ErrorCode.GENERAL_FORBIDDEN.getCode(),
                ErrorCode.GENERAL_FORBIDDEN.getDefaultMessage(),
                getTraceId());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(response);
    }

    /**
     * Handle bad credentials from Spring Security.
     */
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> handleBadCredentials(BadCredentialsException ex) {
        log.warn("Bad credentials: {}", ex.getMessage());

        ErrorResponse response = ErrorResponse.of(
                HttpStatus.UNAUTHORIZED.value(),
                ErrorCode.AUTH_INVALID_CREDENTIALS.getCode(),
                ErrorCode.AUTH_INVALID_CREDENTIALS.getDefaultMessage(),
                getTraceId());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);
    }

    /**
     * Handle Jakarta Bean Validation errors (request body validation).
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        log.warn("Validation failed: {} errors", ex.getBindingResult().getErrorCount());

        Map<String, String> details = new HashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            details.put(fieldError.getField(), fieldError.getDefaultMessage());
        }

        ErrorResponse response = ErrorResponse.of(
                HttpStatus.BAD_REQUEST.value(),
                ErrorCode.GENERAL_VALIDATION_ERROR.getCode(),
                ErrorCode.GENERAL_VALIDATION_ERROR.getDefaultMessage(),
                details,
                getTraceId());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    /**
     * Handle constraint violation (path/query param validation).
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraintViolation(ConstraintViolationException ex) {
        log.warn("Constraint violation: {}", ex.getMessage());

        Map<String, String> details = new HashMap<>();
        ex.getConstraintViolations().forEach(cv -> {
            String field = cv.getPropertyPath().toString();
            details.put(field, cv.getMessage());
        });

        ErrorResponse response = ErrorResponse.of(
                HttpStatus.BAD_REQUEST.value(),
                ErrorCode.GENERAL_VALIDATION_ERROR.getCode(),
                ErrorCode.GENERAL_VALIDATION_ERROR.getDefaultMessage(),
                details,
                getTraceId());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    /**
     * Handle file upload size exceeded.
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        log.warn("File upload too large: {}", ex.getMessage());

        ErrorResponse response = ErrorResponse.of(
                HttpStatus.PAYLOAD_TOO_LARGE.value(),
                ErrorCode.STORAGE_FILE_TOO_LARGE.getCode(),
                ErrorCode.STORAGE_FILE_TOO_LARGE.getDefaultMessage(),
                getTraceId());
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(response);
    }

    /**
     * Handle optimistic locking conflicts (concurrent modification of the same entity) with 409.
     */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleOptimisticLock(ObjectOptimisticLockingFailureException ex) {
        log.warn("Optimistic locking conflict: {}", ex.getMessage());
        ErrorResponse response = ErrorResponse.of(
                HttpStatus.CONFLICT.value(),
                ErrorCode.CONCURRENT_MODIFICATION.getCode(),
                ErrorCode.CONCURRENT_MODIFICATION.getDefaultMessage(),
                getTraceId());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
    }

    /**
     * A constraint (e.g. a unique index hit by a concurrent insert) failed: 409 instead of 500.
     */
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrity(
            org.springframework.dao.DataIntegrityViolationException ex) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        ErrorResponse response = ErrorResponse.of(
                HttpStatus.CONFLICT.value(),
                ErrorCode.CONCURRENT_MODIFICATION.getCode(),
                ErrorCode.CONCURRENT_MODIFICATION.getDefaultMessage(),
                getTraceId());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
    }

    /**
     * Unknown route: 404, not the catch-all 500.
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoResource(NoResourceFoundException ex) {
        ErrorResponse response = ErrorResponse.of(
                HttpStatus.NOT_FOUND.value(),
                ErrorCode.GENERAL_NOT_FOUND.getCode(),
                ErrorCode.GENERAL_NOT_FOUND.getDefaultMessage(),
                getTraceId());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
    }

    /**
     * Malformed request (unreadable JSON, missing/ill-typed parameter): a client error, 400.
     */
    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        MissingServletRequestParameterException.class,
        MissingServletRequestPartException.class,
        MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ErrorResponse> handleBadRequest(Exception ex) {
        log.warn("Malformed request: {}", ex.getMessage());
        ErrorResponse response = ErrorResponse.of(
                HttpStatus.BAD_REQUEST.value(),
                ErrorCode.GENERAL_VALIDATION_ERROR.getCode(),
                ErrorCode.GENERAL_VALIDATION_ERROR.getDefaultMessage(),
                getTraceId());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    /**
     * Catch-all handler for unexpected exceptions.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex) {
        log.error("Unexpected error: {}", ex.getMessage(), ex);

        ErrorResponse response = ErrorResponse.of(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                ErrorCode.GENERAL_INTERNAL_ERROR.getCode(),
                ErrorCode.GENERAL_INTERNAL_ERROR.getDefaultMessage(),
                getTraceId());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
    }

    /**
     * Map business exceptions to HTTP status codes.
     */
    private HttpStatus resolveHttpStatus(BusinessException ex) {
        return switch (ex) {
            case ResourceNotFoundException ignored -> HttpStatus.NOT_FOUND;
            case ForbiddenException ignored -> HttpStatus.FORBIDDEN;
            default -> {
                String code = ex.getErrorCode().getCode();
                if (code.startsWith("AUTH_001")
                        || code.startsWith("AUTH_002")
                        || code.startsWith("AUTH_003")
                        || code.startsWith("AUTH_004")) {
                    yield HttpStatus.UNAUTHORIZED;
                }
                if ("AUTH_007".equals(code) || "AUTH_010".equals(code) || "AUTH_011".equals(code)) {
                    yield HttpStatus.FORBIDDEN;
                }
                if ("AUTH_012".equals(code) || "AUTH_013".equals(code) || "AUTH_015".equals(code)) {
                    yield HttpStatus.CONFLICT;
                }
                if ("PHONE_002".equals(code) || "PHONE_003".equals(code)) {
                    yield HttpStatus.CONFLICT;
                }
                if ("PHONE_004".equals(code)) {
                    yield HttpStatus.NOT_FOUND;
                }
                if ("PHONE_005".equals(code)) {
                    yield HttpStatus.FORBIDDEN;
                }
                if ("AUTH_014".equals(code)) {
                    yield HttpStatus.GONE;
                }
                if ("AUTH_016".equals(code)) {
                    yield HttpStatus.NOT_FOUND;
                }
                if ("CONTRACT_007".equals(code) || "DOCUMENT_002".equals(code)) {
                    yield HttpStatus.ACCEPTED;
                }
                if ("PAYMENT_001".equals(code)
                        || "CHAT_001".equals(code)
                        || "CHAT_002".equals(code)
                        || "CRITERIA_001".equals(code)
                        || "DISPUTE_002".equals(code)
                        || "DISPUTE_003".equals(code)
                        || "MILESTONE_006".equals(code)
                        || "ORDER_006".equals(code)
                        || "ORDER_008".equals(code)
                        || "ORDER_012".equals(code)
                        || "ORDER_013".equals(code)
                        || "ORDER_015".equals(code)
                        || "ORDER_016".equals(code)
                        || "CONTRACT_008".equals(code)
                        || "CONTRACT_009".equals(code)) {
                    yield HttpStatus.CONFLICT;
                }
                if ("GENERAL_005".equals(code)) {
                    yield HttpStatus.TOO_MANY_REQUESTS;
                }
                if ("DESIGN_002".equals(code)) {
                    yield HttpStatus.PAYMENT_REQUIRED;
                }
                if ("DESIGN_005".equals(code)
                        || "DESIGN_006".equals(code)
                        || "ESTIMATE_001".equals(code)
                        || "ESTIMATE_003".equals(code)
                        || "ESTIMATE_012".equals(code)) {
                    yield HttpStatus.CONFLICT;
                }
                if ("DOCUMENT_003".equals(code)) {
                    yield HttpStatus.TOO_MANY_REQUESTS;
                }
                yield HttpStatus.BAD_REQUEST;
            }
        };
    }
}
