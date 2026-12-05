package kz.stroycheck.scheduler;

import java.time.Clock;
import java.time.OffsetDateTime;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.service.MilestoneService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Notifies both parties and admins once when the REWORK deadline set by a dispute decision has passed
 * (the milestone stays in REWORK).
 */
@Component
@RequiredArgsConstructor
public class ReworkDeadlineScheduler {

    static final String LOCK_KEY = "lock:scheduler:rework-deadline";

    private final MilestoneRepository milestoneRepository;
    private final MilestoneService milestoneService;
    private final StringRedisTemplate redisTemplate;
    private final Clock clock;

    @Scheduled(fixedRateString = "${app.scheduling.rework-deadline-rate:3600000}")
    public void run() {
        PaymentBatchRunner.withLock(redisTemplate, LOCK_KEY, this::notifyOverdue);
    }

    int notifyOverdue() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        return PaymentBatchRunner.process(
                "rework-deadline",
                page -> milestoneRepository.findOverdueReworkIds(now, page),
                milestoneService::notifyReworkOverdue);
    }
}
