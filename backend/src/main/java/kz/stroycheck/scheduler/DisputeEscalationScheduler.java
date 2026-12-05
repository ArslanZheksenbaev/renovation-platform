package kz.stroycheck.scheduler;

import java.time.Clock;
import java.time.OffsetDateTime;
import kz.stroycheck.repository.DisputeRepository;
import kz.stroycheck.service.DisputeService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Hands disputes over to the moderator once the parties' 48-hour negotiation window has passed
 * (OPEN / NEGOTIATING → MODERATING).
 */
@Component
@RequiredArgsConstructor
public class DisputeEscalationScheduler {

    static final String LOCK_KEY = "lock:scheduler:dispute-escalation";

    private final DisputeRepository disputeRepository;
    private final DisputeService disputeService;
    private final StringRedisTemplate redisTemplate;
    private final Clock clock;

    @Scheduled(fixedRateString = "${app.scheduling.dispute-escalation-rate:900000}")
    public void run() {
        PaymentBatchRunner.withLock(redisTemplate, LOCK_KEY, this::escalateOverdue);
    }

    int escalateOverdue() {
        OffsetDateTime cutoff = OffsetDateTime.now(clock).minus(DisputeService.NEGOTIATION_PERIOD);
        return PaymentBatchRunner.process(
                "dispute-escalation",
                page -> disputeRepository.findIdsOpenedBefore(DisputeService.NEGOTIATION_STATUSES, cutoff, page),
                disputeService::escalateToModerator);
    }
}
