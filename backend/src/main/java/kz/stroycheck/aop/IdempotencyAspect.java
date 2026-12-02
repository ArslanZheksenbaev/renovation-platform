package kz.stroycheck.aop;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Aspect
@Component
@Slf4j
@RequiredArgsConstructor
public class IdempotencyAspect {

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final ExpressionParser parser = new SpelExpressionParser();
    private final Map<String, Expression> expressionCache = new ConcurrentHashMap<>();

    @Around("@annotation(idempotentAnnotation)")
    public Object processIdempotency(ProceedingJoinPoint joinPoint, Idempotent idempotentAnnotation) throws Throwable {
        String key = null;

        if (!idempotentAnnotation.keyExpression().isEmpty()) {
            key = evaluateSpel(joinPoint, idempotentAnnotation.keyExpression());
        } else {
            key = getHeaderKey();
        }

        if (key == null || key.isBlank()) {
            log.warn("Idempotency key is missing. Proceeding without idempotency guarantee.");
            return joinPoint.proceed();
        }

        String redisKey = "idempotency:" + key;

        Boolean acquired = redisTemplate
                .opsForValue()
                .setIfAbsent(redisKey, "processing", Duration.ofSeconds(idempotentAnnotation.ttlSeconds()));

        if (Boolean.FALSE.equals(acquired)) {
            String state = redisTemplate.opsForValue().get(redisKey);
            if ("processing".equals(state)) {
                log.warn("Concurrent request detected for key: {}", key);
                throw new BusinessException(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "Request is already being processed. Please wait.");
            } else {
                log.warn("Duplicate request detected for already processed key: {}", key);
                try {
                    Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();
                    if (ResponseEntity.class.isAssignableFrom(method.getReturnType())) {
                        return readCachedResponseEntity(state, method);
                    }
                    return objectMapper.readValue(state, objectMapper.constructType(method.getGenericReturnType()));
                } catch (Exception e) {
                    log.error("Failed to deserialize cached response for key: {}", key, e);
                    throw new BusinessException(ErrorCode.IDEMPOTENCY_CONFLICT, "Request was already processed.");
                }
            }
        }

        try {
            Object result = joinPoint.proceed();
            try {
                String jsonResult = result instanceof ResponseEntity<?> entity
                        ? objectMapper.writeValueAsString(
                                new CachedResponse(entity.getStatusCode().value(), entity.getBody()))
                        : objectMapper.writeValueAsString(result);
                redisTemplate
                        .opsForValue()
                        .set(redisKey, jsonResult, Duration.ofSeconds(idempotentAnnotation.ttlSeconds()));
            } catch (Exception e) {
                log.warn("Failed to serialize response for idempotency cache. Storing 'done' state instead.", e);
                redisTemplate
                        .opsForValue()
                        .set(redisKey, "done", Duration.ofSeconds(idempotentAnnotation.ttlSeconds()));
            }
            return result;
        } catch (Exception e) {
            log.info("Delete redis key");
            redisTemplate.delete(redisKey);
            throw e;
        }
    }

    /** ResponseEntity has no Jackson creator, so only status + body are cached and the entity is rebuilt. */
    record CachedResponse(int status, Object body) {}

    private ResponseEntity<Object> readCachedResponseEntity(String state, Method method) throws Exception {
        JsonNode node = objectMapper.readTree(state);
        JavaType bodyType = objectMapper.constructType(Object.class);
        if (method.getGenericReturnType() instanceof ParameterizedType pt) {
            bodyType = objectMapper.constructType(pt.getActualTypeArguments()[0]);
        }
        JsonNode bodyNode = node.get("body");
        Object body = bodyNode == null || bodyNode.isNull() ? null : objectMapper.convertValue(bodyNode, bodyType);
        return ResponseEntity.status(node.get("status").asInt()).body(body);
    }

    private String evaluateSpel(ProceedingJoinPoint joinPoint, String expression) {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        Object[] args = joinPoint.getArgs();
        String[] paramNames = signature.getParameterNames();

        EvaluationContext context = new StandardEvaluationContext();
        if (paramNames != null) {
            for (int i = 0; i < args.length; i++) {
                context.setVariable(paramNames[i], args[i]);
            }
        }

        Expression expr = expressionCache.computeIfAbsent(expression, parser::parseExpression);
        return expr.getValue(context, String.class);
    }

    private String getHeaderKey() {
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            HttpServletRequest request = attributes.getRequest();
            return request.getHeader("Idempotency-Key");
        }
        return null;
    }
}
