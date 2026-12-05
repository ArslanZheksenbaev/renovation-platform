package kz.stroycheck.design.scheduler;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.design.DesignTestSupport;
import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.design.repository.DesignGenerationRepository;
import kz.stroycheck.design.service.DesignGenerationLifecycle;
import kz.stroycheck.design.service.DesignNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class DesignGenerationWatchdogTest {

    private static final String NOW = "2026-11-28T05:00:00Z";

    @Mock
    private DesignGenerationRepository repository;

    @Mock
    private DesignGenerationLifecycle lifecycle;

    @Mock
    private DesignNotifier notifier;

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOps;

    private DesignGenerationWatchdog watchdog;

    @BeforeEach
    void setUp() {
        watchdog = new DesignGenerationWatchdog(
                repository, lifecycle, notifier, DesignTestSupport.properties(), redis, DesignTestSupport.clockAt(NOW));
    }

    @Test
    void stuckGenerations_areFailedWithTimeoutAndTheUsersAreNotified() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        DesignGeneration ga = DesignGeneration.builder().id(a).build();
        DesignGeneration gb = DesignGeneration.builder().id(b).build();
        when(repository.findStuckIds(any(), any(), any(Pageable.class)))
                .thenReturn(List.of(a, b))
                .thenReturn(List.of(a, b));
        when(lifecycle.failIfStuck(eq(a), any(), any())).thenReturn(Optional.of(ga));
        when(lifecycle.failIfStuck(eq(b), any(), any())).thenReturn(Optional.of(gb));

        int failed = watchdog.failStuck();

        assertEquals(2, failed);
        verify(notifier).notifyFailed(ga);
        verify(notifier).notifyFailed(gb);
    }

    @Test
    void cutoffs_are5MinutesForProcessingAnd15ForQueued() {
        when(repository.findStuckIds(any(), any(), any(Pageable.class))).thenReturn(List.of());

        watchdog.failStuck();

        ArgumentCaptor<OffsetDateTime> processing = ArgumentCaptor.forClass(OffsetDateTime.class);
        ArgumentCaptor<OffsetDateTime> queued = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(repository).findStuckIds(processing.capture(), queued.capture(), any(Pageable.class));
        OffsetDateTime now = OffsetDateTime.parse(NOW);
        assertEquals(now.minus(Duration.ofMinutes(5)), processing.getValue());
        assertEquals(now.minus(Duration.ofMinutes(15)), queued.getValue());
    }

    @Test
    void generationFinishedMeanwhile_isNotNotified() {
        UUID a = UUID.randomUUID();
        when(repository.findStuckIds(any(), any(), any(Pageable.class))).thenReturn(List.of(a));
        when(lifecycle.failIfStuck(eq(a), any(), any())).thenReturn(Optional.empty());

        assertEquals(0, watchdog.failStuck());

        verifyNoInteractions(notifier);
    }

    @Test
    void oneFailure_doesNotStopTheOthers_andIsNotRetriedInTheSameRun() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        DesignGeneration gb = DesignGeneration.builder().id(b).build();
        when(repository.findStuckIds(any(), any(), any(Pageable.class))).thenReturn(List.of(a, b));
        when(lifecycle.failIfStuck(eq(a), any(), any())).thenThrow(new IllegalStateException("db"));
        when(lifecycle.failIfStuck(eq(b), any(), any())).thenReturn(Optional.of(gb));

        assertEquals(1, watchdog.failStuck());

        verify(lifecycle, times(1)).failIfStuck(eq(a), any(), any());
        verify(notifier).notifyFailed(gb);
    }

    @Test
    void run_skipsWhenAnotherInstanceHoldsTheLock() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(eq(DesignGenerationWatchdog.LOCK_KEY), any(), any(Duration.class)))
                .thenReturn(false);

        watchdog.run();

        verifyNoInteractions(repository);
    }

    @Test
    void run_withTheLock_worksAndReleasesIt() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(eq(DesignGenerationWatchdog.LOCK_KEY), any(), any(Duration.class)))
                .thenReturn(true);
        when(repository.findStuckIds(any(), any(), any(Pageable.class))).thenReturn(List.of());

        watchdog.run();

        verify(repository).findStuckIds(any(), any(), any(Pageable.class));
        verify(redis).delete(DesignGenerationWatchdog.LOCK_KEY);
    }
}
