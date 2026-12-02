package kz.stroycheck.scheduler;

import java.time.Clock;
import java.time.OffsetDateTime;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.service.OrderPublicationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Returns published orders whose publication period has passed to DRAFT: the active responses become EXPIRED and
 * the customer is told (TZ-4, section 5.3).
 */
@Component
@RequiredArgsConstructor
public class PublicationExpiryScheduler {

    static final String LOCK_KEY = "lock:scheduler:publication-expiry";

    private final OrderRepository orderRepository;
    private final OrderPublicationService publicationService;
    private final StringRedisTemplate redisTemplate;
    private final Clock clock;

    @Scheduled(fixedRateString = "${app.scheduling.publication-expiry-rate:3600000}")
    public void run() {
        PaymentBatchRunner.withLock(redisTemplate, LOCK_KEY, this::expireOverdue);
    }

    int expireOverdue() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        return PaymentBatchRunner.process(
                "publication-expiry",
                page -> orderRepository.findExpiredPublishedIds(now, page),
                publicationService::expire);
    }
}
