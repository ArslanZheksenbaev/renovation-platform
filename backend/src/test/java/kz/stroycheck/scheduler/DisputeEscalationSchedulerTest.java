package kz.stroycheck.scheduler;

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
import kz.stroycheck.repository.DisputeRepository;
import kz.stroycheck.service.DisputeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class DisputeEscalationSchedulerTest {

    @Mock
    private DisputeRepository disputeRepository;

    @Mock
    private DisputeService disputeService;

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOps;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-24T10:00:00Z"), ZoneId.of("Asia/Almaty"));

    @Test
    void run_EscalatesDisputesOlderThanNegotiationWindow_AndReleasesLock() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(true);
        UUID id = UUID.randomUUID();
        List<UUID> done = new ArrayList<>();
        OffsetDateTime cutoff = OffsetDateTime.now(clock).minus(DisputeService.NEGOTIATION_PERIOD);
        when(disputeRepository.findIdsOpenedBefore(eq(DisputeService.NEGOTIATION_STATUSES), eq(cutoff), any()))
                .thenAnswer(inv -> done.isEmpty() ? List.of(id) : List.of());
        when(disputeService.escalateToModerator(id)).thenAnswer(inv -> done.add(id));

        new DisputeEscalationScheduler(disputeRepository, disputeService, redis, clock).run();

        verify(disputeService).escalateToModerator(id);
        verify(redis).delete(DisputeEscalationScheduler.LOCK_KEY);
    }

    @Test
    void run_LockHeld_Skips() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(false);

        new DisputeEscalationScheduler(disputeRepository, disputeService, redis, clock).run();

        verifyNoInteractions(disputeRepository, disputeService);
    }
}
