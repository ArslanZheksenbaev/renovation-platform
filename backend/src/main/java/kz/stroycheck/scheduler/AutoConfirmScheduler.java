package kz.stroycheck.scheduler;

import java.time.Duration;
import java.time.OffsetDateTime;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.MilestoneStatus;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.service.MilestoneService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class AutoConfirmScheduler {

    private final MilestoneRepository milestoneRepository;
    private final MilestoneService milestoneService;
    private final StringRedisTemplate stringRedisTemplate;
    private final java.time.Clock clock;

    @Scheduled(fixedRateString = "${app.scheduling.auto-confirm-rate:3600000}")
    public void processAutoConfirmations() {
        String lockKey = "lock:scheduler:auto-confirm";
        Boolean acquired = stringRedisTemplate.opsForValue().setIfAbsent(lockKey, "locked", Duration.ofMinutes(10));
        if (acquired == null || !acquired) {
            log.debug("Auto-confirmation scheduler lock already held by another instance. Skipping.");
            return;
        }

        try {
            log.info("Running auto-confirmation scheduler...");

            int batchSize = 100;
            int totalConfirmed = 0;
            java.util.Set<java.util.UUID> failedIds = new java.util.HashSet<>();
            org.springframework.data.domain.Page<Milestone> batch;

            do {
                batch = milestoneRepository.findByStatusAndAutoConfirmAtBefore(
                        MilestoneStatus.SUBMITTED,
                        OffsetDateTime.now(clock),
                        org.springframework.data.domain.PageRequest.of(0, batchSize));

                boolean processedAny = false;
                for (Milestone m : batch) {
                    if (failedIds.contains(m.getId())) {
                        continue;
                    }
                    try {
                        log.info("Auto-confirming milestone id={}", m.getId());
                        if (milestoneService.autoConfirmMilestone(m.getId())) {
                            totalConfirmed++;
                            processedAny = true;
                        } else {
                            failedIds.add(m.getId()); // no longer eligible
                        }
                    } catch (Exception e) {
                        log.error("Failed to auto-confirm milestone id={}", m.getId(), e);
                        failedIds.add(m.getId());
                    }
                }

                if (!processedAny) {
                    break;
                }
            } while (!batch.isEmpty() && totalConfirmed < 10000);

            if (totalConfirmed > 0) {
                log.info("Auto-confirmation completed: {} milestones confirmed", totalConfirmed);
            }
        } finally {
            stringRedisTemplate.delete(lockKey);
        }
    }
}
