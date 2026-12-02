package kz.stroycheck.aop;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Method;
import java.time.Duration;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.exception.BusinessException;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@ExtendWith(MockitoExtension.class)
class IdempotencyAspectTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @InjectMocks
    private IdempotencyAspect idempotencyAspect;

    @Mock
    private ProceedingJoinPoint joinPoint;

    @Mock
    private MethodSignature methodSignature;

    @Mock
    private Idempotent idempotentAnnotation;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    public String dummyMethod(String arg) {
        return "result";
    }

    @Test
    void processIdempotency_MissingKey_ShouldProceed() throws Throwable {
        when(idempotentAnnotation.keyExpression()).thenReturn("");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));

        when(joinPoint.proceed()).thenReturn("result");

        Object result = idempotencyAspect.processIdempotency(joinPoint, idempotentAnnotation);

        assertEquals("result", result);
        verify(redisTemplate, never()).opsForValue();
    }

    @Test
    void processIdempotency_ConcurrentRequest_ShouldThrowConflict() throws Throwable {
        when(idempotentAnnotation.keyExpression()).thenReturn("#arg");
        when(idempotentAnnotation.ttlSeconds()).thenReturn(60L);

        Method method = getClass().getMethod("dummyMethod", String.class);
        when(joinPoint.getSignature()).thenReturn(methodSignature);
        when(methodSignature.getMethod()).thenReturn(method);
        when(joinPoint.getArgs()).thenReturn(new Object[] {"my-key"});
        when(methodSignature.getParameterNames()).thenReturn(new String[] {"arg"});

        when(valueOperations.setIfAbsent(anyString(), eq("processing"), any(Duration.class)))
                .thenReturn(Boolean.FALSE);
        when(valueOperations.get(anyString())).thenReturn("processing");

        assertThrows(BusinessException.class, () -> {
            idempotencyAspect.processIdempotency(joinPoint, idempotentAnnotation);
        });
    }

    @Test
    void processIdempotency_DuplicateRequest_ShouldReturnCached() throws Throwable {
        when(idempotentAnnotation.keyExpression()).thenReturn("#arg");
        when(idempotentAnnotation.ttlSeconds()).thenReturn(60L);

        Method method = getClass().getMethod("dummyMethod", String.class);
        when(joinPoint.getSignature()).thenReturn(methodSignature);
        when(methodSignature.getMethod()).thenReturn(method);
        when(joinPoint.getArgs()).thenReturn(new Object[] {"my-key"});
        when(methodSignature.getParameterNames()).thenReturn(new String[] {"arg"});

        when(valueOperations.setIfAbsent(anyString(), eq("processing"), any(Duration.class)))
                .thenReturn(Boolean.FALSE);
        when(valueOperations.get(anyString())).thenReturn("\"cached-result\"");

        when(objectMapper.constructType((java.lang.reflect.Type) any())).thenReturn(null);
        when(objectMapper.readValue(anyString(), (com.fasterxml.jackson.databind.JavaType) any()))
                .thenReturn("cached-result");

        Object result = idempotencyAspect.processIdempotency(joinPoint, idempotentAnnotation);
        assertEquals("cached-result", result);
    }

    @Test
    void processIdempotency_Success() throws Throwable {
        when(idempotentAnnotation.keyExpression()).thenReturn("");
        when(idempotentAnnotation.ttlSeconds()).thenReturn(60L);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Idempotency-Key", "header-key");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        when(valueOperations.setIfAbsent(anyString(), eq("processing"), any(Duration.class)))
                .thenReturn(Boolean.TRUE);
        when(joinPoint.proceed()).thenReturn("real-result");
        when(objectMapper.writeValueAsString("real-result")).thenReturn("\"real-result\"");

        Object result = idempotencyAspect.processIdempotency(joinPoint, idempotentAnnotation);

        assertEquals("real-result", result);
        verify(valueOperations).set(eq("idempotency:header-key"), eq("\"real-result\""), any(Duration.class));
    }
}
