package kz.stroycheck.security;

import java.time.Duration;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Redis counters limiting authentication attempts per client IP.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthRateLimiter {

    private static final int MAX_REGISTER_ATTEMPTS = 5;
    private static final Duration REGISTER_WINDOW = Duration.ofHours(1);
    private static final int MAX_GOOGLE_ATTEMPTS = 10;
    private static final Duration GOOGLE_WINDOW = Duration.ofMinutes(15);

    private final StringRedisTemplate redisTemplate;

    /** Registration (also the profile step of the Google sign-up): every attempt counts. */
    public void checkRegister(String clientIp) {
        checkAndIncrement(
                "rate_limit:register:" + clientIp,
                MAX_REGISTER_ATTEMPTS,
                REGISTER_WINDOW,
                "Too many registration attempts. Please try again later.");
    }

    /** Sign-in/link through Google: every attempt counts. */
    public void checkGoogle(String clientIp) {
        checkAndIncrement(
                "rate_limit:google:" + clientIp,
                MAX_GOOGLE_ATTEMPTS,
                GOOGLE_WINDOW,
                "Too many Google sign-in attempts. Please try again later.");
    }

    /** Check and increment the counter in one step. */
    public void checkAndIncrement(String key, int maxAttempts, Duration window, String errorMessage) {
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, window);
        }
        if (count != null && count > maxAttempts) {
            log.warn("Rate limit exceeded for key: {}", key);
            throw new BusinessException(ErrorCode.GENERAL_RATE_LIMIT, errorMessage);
        }
    }

    /** Check the counter without incrementing it. */
    public void checkThreshold(String key, int maxAttempts, String errorMessage) {
        String val = redisTemplate.opsForValue().get(key);
        if (val != null) {
            try {
                int count = Integer.parseInt(val);
                if (count >= maxAttempts) {
                    log.warn("Rate limit exceeded for key: {}", key);
                    throw new BusinessException(ErrorCode.GENERAL_RATE_LIMIT, errorMessage);
                }
            } catch (NumberFormatException ignored) {
                log.warn("Corrupted rate limit key in Redis: {}. Expected an integer but got: '{}'", key, val, ignored);
            }
        }
    }

    /** Increment the counter (a failed login attempt). */
    public void increment(String key, Duration window) {
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, window);
        }
    }
}
