package kz.stroycheck.aop;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.lang.reflect.Method;
import java.time.Duration;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.dto.ApiResponse;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Controllers return {@code ResponseEntity}, which Jackson cannot deserialize. The aspect caches only
 * status + body and rebuilds the entity, so a repeated request gets the same response instead of an error.
 */
@ExtendWith(MockitoExtension.class)
class IdempotencyAspectResponseEntityTest {

    record Payload(String status, long amount) {}

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private ProceedingJoinPoint joinPoint;

    @Mock
    private MethodSignature signature;

    @Mock
    private Idempotent idempotent;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private IdempotencyAspect aspect;

    public ResponseEntity<ApiResponse<Payload>> endpoint() {
        return null;
    }

    @BeforeEach
    void setUp() throws Exception {
        aspect = new IdempotencyAspect(redisTemplate, objectMapper);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(idempotent.keyExpression()).thenReturn("");
        when(idempotent.ttlSeconds()).thenReturn(60L);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Idempotency-Key", "key-1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void responseEntity_IsCachedAndReplayed() throws Throwable {
        ResponseEntity<ApiResponse<Payload>> original = ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(new Payload("MARKED_PAID", 5L), "ok"));

        // first call: proceeds and stores status + body
        when(valueOperations.setIfAbsent(eq("idempotency:key-1"), eq("processing"), any(Duration.class)))
                .thenReturn(true);
        when(joinPoint.proceed()).thenReturn(original);
        assertSame(original, aspect.processIdempotency(joinPoint, idempotent));
        ArgumentCaptor<String> stored = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq("idempotency:key-1"), stored.capture(), any(Duration.class));

        // second call: same key → cached response, method is not executed again
        Method method = getClass().getMethod("endpoint");
        when(joinPoint.getSignature()).thenReturn(signature);
        when(signature.getMethod()).thenReturn(method);
        when(valueOperations.setIfAbsent(anyString(), eq("processing"), any(Duration.class)))
                .thenReturn(false);
        when(valueOperations.get("idempotency:key-1")).thenReturn(stored.getValue());

        Object replay = aspect.processIdempotency(joinPoint, idempotent);

        verify(joinPoint, times(1)).proceed();
        ResponseEntity<?> entity = assertInstanceOf(ResponseEntity.class, replay);
        assertEquals(201, entity.getStatusCode().value());
        ApiResponse<?> body = assertInstanceOf(ApiResponse.class, entity.getBody());
        assertEquals("ok", body.message());
        Payload payload = assertInstanceOf(Payload.class, body.data());
        assertEquals(new Payload("MARKED_PAID", 5L), payload);
    }
}
