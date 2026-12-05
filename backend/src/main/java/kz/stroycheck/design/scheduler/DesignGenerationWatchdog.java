package kz.stroycheck.design.scheduler;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.repository.DesignGenerationRepository;
import kz.stroycheck.design.service.DesignGenerationLifecycle;
import kz.stroycheck.design.service.DesignNotifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Fails generations the worker did not finish: PROCESSING longer than 5 minutes (the worker died) and QUEUED
 * longer than 15 minutes (the event was lost). The quota is refunded (TZ-9, p. 4.7). One instance at a time:
 * Redis lock, like the other schedulers.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = DesignProperties.PREFIX, name = "enabled", havingValue = "true", matchIfMissing = true)
public class DesignGenerationWatchdog {

    static final String LOCK_KEY = "lock:scheduler:design-watchdog";
    static final int BATCH_SIZE = 100;

    private final DesignGenerationRepository generationRepository;
    private final DesignGenerationLifecycle lifecycle;
    private final DesignNotifier notifier;
    private final DesignProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final Clock clock;

    @Scheduled(fixedRateString = "${stroycheck.design.watchdog.rate:60000}")
    public void run() {
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(LOCK_KEY, "locked", Duration.ofMinutes(5));
        if (acquired == null || !acquired) {
            log.debug("Scheduler lock {} is held by another instance. Skipping.", LOCK_KEY);
            return;
        }
        try {
            failStuck();
        } finally {
            redisTemplate.delete(LOCK_KEY);
        }
    }

    /** @return number of generations failed in this run */
    int failStuck() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime processingBefore = now.minus(properties.getWatchdog().getProcessingTimeout());
        OffsetDateTime queuedBefore = now.minus(properties.getWatchdog().getQueuedTimeout());

        Set<UUID> seen = new HashSet<>();
        int failed = 0;
        while (true) {
            List<UUID> ids = generationRepository.findStuckIds(
                    processingBefore, queuedBefore, PageRequest.of(0, BATCH_SIZE + seen.size()));
            List<UUID> fresh = ids.stream().filter(id -> !seen.contains(id)).toList();
            if (fresh.isEmpty()) {
                break;
            }
            for (UUID id : fresh) {
                seen.add(id);
                try {
                    var result = lifecycle.failIfStuck(id, processingBefore, queuedBefore);
                    if (result.isPresent()) {
                        failed++;
                        notifier.notifyFailed(result.get());
                    }
                } catch (Exception e) {
                    log.warn("Design watchdog: cannot fail generation {}: {}", id, e.getMessage());
                }
            }
        }
        if (failed > 0) {
            log.warn("Design watchdog: {} stuck generations failed with TIMEOUT", failed);
        }
        return failed;
    }
}
