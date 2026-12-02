package kz.stroycheck.service;

import java.time.Duration;
import java.util.UUID;
import kz.stroycheck.config.PhoneProperties;
import kz.stroycheck.config.SmsConfig;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * SMS limits shared by the contract signature and the phone verification (TZ-6, p. 4.4).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SmsRateLimiter {

    private static final Duration USER_WINDOW = Duration.ofMinutes(10);
    private static final Duration PHONE_WINDOW = Duration.ofHours(24);

    private final StringRedisTemplate redisTemplate;
    private final SmsConfig smsConfig;
    private final PhoneProperties phoneProperties;

    /** Per user: counts the request and rejects it over the limit. */
    public void checkUser(UUID userId) {
        String key = "rate_limit:sms:" + userId;
        Long recentCount = redisTemplate.opsForValue().increment(key);
        if (recentCount != null && recentCount == 1L) {
            redisTemplate.expire(key, USER_WINDOW);
        }
        if (recentCount != null && recentCount > smsConfig.getRateLimitPer10min()) {
            throw new BusinessException(ErrorCode.SMS_RATE_LIMITED);
        }
    }

    /** Per recipient number: only rejects, nothing is counted until the SMS has really gone out. */
    public void checkPhone(String phone) {
        String value = redisTemplate.opsForValue().get(phoneKey(phone));
        if (value == null) {
            return;
        }
        try {
            if (Long.parseLong(value) >= phoneProperties.getSmsPerPhonePerDay()) {
                throw new BusinessException(ErrorCode.SMS_RATE_LIMITED);
            }
        } catch (NumberFormatException e) {
            log.warn("Corrupted SMS counter in Redis for a phone, ignoring it");
        }
    }

    /** Counts an SMS that was really sent to the number. */
    public void recordPhoneSent(String phone) {
        String key = phoneKey(phone);
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, PHONE_WINDOW);
        }
    }

    private static String phoneKey(String phone) {
        return "rate_limit:sms_phone:" + phone;
    }
}
