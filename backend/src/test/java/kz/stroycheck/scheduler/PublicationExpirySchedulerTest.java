package kz.stroycheck.scheduler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.service.OrderPublicationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class PublicationExpirySchedulerTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderPublicationService publicationService;

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOps;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-25T10:00:00Z"), ZoneId.of("Asia/Almaty"));
    private PublicationExpiryScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new PublicationExpiryScheduler(orderRepository, publicationService, redis, clock);
    }

    @Test
    void run_ExpiresOverdueOrders_AndReleasesLock() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(true);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        List<UUID> done = new ArrayList<>();
        when(orderRepository.findExpiredPublishedIds(eq(OffsetDateTime.now(clock)), any()))
                .thenAnswer(inv -> done.isEmpty() ? List.of(first, second) : List.of());
        when(publicationService.expire(any(UUID.class))).thenAnswer(inv -> done.add(inv.getArgument(0)));

        scheduler.run();

        verify(publicationService).expire(first);
        verify(publicationService).expire(second);
        verify(redis).delete(PublicationExpiryScheduler.LOCK_KEY);
    }

    @Test
    void run_LockHeldByAnotherInstance_Skips() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(false);

        scheduler.run();

        verifyNoInteractions(orderRepository, publicationService);
        verify(redis, never()).delete(anyString());
    }

    @Test
    void expireOverdue_FailureOfOneOrderDoesNotStopTheRest() {
        UUID broken = UUID.randomUUID();
        UUID fine = UUID.randomUUID();
        List<UUID> done = new ArrayList<>();
        when(orderRepository.findExpiredPublishedIds(any(), any()))
                .thenAnswer(inv -> done.contains(fine) ? List.of() : List.of(broken, fine));
        when(publicationService.expire(broken)).thenThrow(new IllegalStateException("optimistic lock"));
        when(publicationService.expire(fine)).thenAnswer(inv -> done.add(fine));

        assertEquals(1, scheduler.expireOverdue());

        verify(publicationService).expire(fine);
    }
}
