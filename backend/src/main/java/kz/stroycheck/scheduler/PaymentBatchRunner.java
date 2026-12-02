package kz.stroycheck.scheduler;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Shared helper for payment schedulers: Redis lock (same pattern as {@link AutoConfirmScheduler}) and batched
 * processing where every item runs in its own transaction and a failure of one item does not stop the rest.
 */
@Slf4j
final class PaymentBatchRunner {

    static final int BATCH_SIZE = 100;
    static final int SAFETY_LIMIT = 10_000;

    private PaymentBatchRunner() {}

    /** Runs {@code job} only if the lock was acquired. Returns false if another instance holds it. */
    static boolean withLock(StringRedisTemplate redis, String lockKey, Runnable job) {
        Boolean acquired = redis.opsForValue().setIfAbsent(lockKey, "locked", Duration.ofMinutes(10));
        if (acquired == null || !acquired) {
            log.debug("Scheduler lock {} is held by another instance. Skipping.", lockKey);
            return false;
        }
        try {
            job.run();
            return true;
        } finally {
            redis.delete(lockKey);
        }
    }

    /**
     * Repeatedly fetches the first page of candidate ids and processes them until nothing is left.
     * Items that failed or were skipped are remembered and not retried within this run.
     *
     * @return number of successfully processed items
     */
    static int process(String name, Function<Pageable, List<UUID>> fetch, Predicate<UUID> action) {
        Set<UUID> done = new HashSet<>();
        int processed = 0;
        while (processed < SAFETY_LIMIT) {
            List<UUID> ids = fetch.apply(PageRequest.of(0, BATCH_SIZE + done.size()));
            List<UUID> fresh = ids.stream().filter(id -> !done.contains(id)).toList();
            if (fresh.isEmpty()) {
                break;
            }
            for (UUID id : fresh) {
                done.add(id);
                try {
                    if (action.test(id)) {
                        processed++;
                    }
                } catch (Exception e) {
                    // e.g. optimistic locking conflict: the brigade pressed a button at the same moment
                    log.warn("{}: failed to process payment id={}: {}", name, id, e.getMessage());
                }
            }
        }
        if (processed > 0) {
            log.info("{}: processed {} payments", name, processed);
        }
        return processed;
    }
}
