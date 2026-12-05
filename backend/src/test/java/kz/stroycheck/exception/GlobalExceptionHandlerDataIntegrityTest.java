package kz.stroycheck.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;

class GlobalExceptionHandlerDataIntegrityTest {

    @Test
    void uniqueIndexViolationIsAnswered_WithConflict_NotServerError() {
        ResponseEntity<ErrorResponse> response = new GlobalExceptionHandler()
                .handleDataIntegrity(new DataIntegrityViolationException(
                        "duplicate key value violates unique constraint uq_order_responses_pending"));

        assertEquals(409, response.getStatusCode().value());
        assertEquals(
                ErrorCode.CONCURRENT_MODIFICATION.getCode(), response.getBody().code());
    }
}
