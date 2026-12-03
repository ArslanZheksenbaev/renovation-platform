package kz.stroycheck.scheduler;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.service.MilestoneService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class ReworkDeadlineSchedulerTest {

    @Mock
    private MilestoneRepository milestoneRepository;

    @Mock
    private MilestoneService milestoneService;

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOps;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-24T10:00:00Z"), ZoneId.of("Asia/Almaty"));

    @Test
    void run_NotifiesOverdueMilestones_AndReleasesLock() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(true);
        UUID id = UUID.randomUUID();
        List<UUID> done = new ArrayList<>();
        when(milestoneRepository.findOverdueReworkIds(eq(OffsetDateTime.now(clock)), any()))
                .thenAnswer(inv -> done.isEmpty() ? List.of(id) : List.of());
        when(milestoneService.notifyReworkOverdue(id)).thenAnswer(inv -> done.add(id));

        new ReworkDeadlineScheduler(milestoneRepository, milestoneService, redis, clock).run();

        verify(milestoneService).notifyReworkOverdue(id);
        verify(redis).delete(ReworkDeadlineScheduler.LOCK_KEY);
    }

    @Test
    void run_LockHeld_Skips() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(false);

        new ReworkDeadlineScheduler(milestoneRepository, milestoneService, redis, clock).run();

        verifyNoInteractions(milestoneRepository, milestoneService);
    }
}
