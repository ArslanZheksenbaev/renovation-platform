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
import kz.stroycheck.config.PaymentProperties;
import kz.stroycheck.entity.StagePaymentStatus;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.service.StagePaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentSchedulersTest {

    private static final Instant NOW = Instant.parse("2026-11-24T10:00:00Z");

    @Mock
    private StagePaymentRepository repository;

    @Mock
    private StagePaymentService service;

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOps;

    private final PaymentProperties properties = new PaymentProperties();
    private final Clock clock = Clock.fixed(NOW, ZoneId.of("Asia/Almaty"));

    private PaymentAutoConfirmScheduler autoConfirmScheduler;
    private PaymentReminderScheduler reminderScheduler;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(true);
        autoConfirmScheduler = new PaymentAutoConfirmScheduler(repository, service, properties, redis, clock);
        reminderScheduler = new PaymentReminderScheduler(repository, service, properties, redis, clock);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    /** Simulates a query whose result shrinks as items get processed. */
    private static List<UUID> remaining(List<UUID> all, List<UUID> processed) {
        List<UUID> left = new ArrayList<>(all);
        left.removeAll(processed);
        return left;
    }

    @Test
    void autoConfirm_Run_WarnsThenConfirms_AndReleasesLock() {
        UUID toWarn = UUID.randomUUID();
        UUID toConfirm = UUID.randomUUID();
        List<UUID> warned = new ArrayList<>();
        List<UUID> confirmed = new ArrayList<>();
        when(repository.findIdsToWarn(eq(now().plusDays(1)), any(Pageable.class)))
                .thenAnswer(inv -> remaining(List.of(toWarn), warned));
        when(repository.findIdsToAutoConfirm(eq(now()), eq(now().minusDays(1)), any(Pageable.class)))
                .thenAnswer(inv -> remaining(List.of(toConfirm), confirmed));
        when(service.warnAutoConfirm(toWarn)).thenAnswer(inv -> warned.add(toWarn));
        when(service.autoConfirm(toConfirm)).thenAnswer(inv -> confirmed.add(toConfirm));

        autoConfirmScheduler.run();

        verify(service).warnAutoConfirm(toWarn);
        verify(service).autoConfirm(toConfirm);
        verify(redis).delete(PaymentAutoConfirmScheduler.LOCK_KEY);
    }

    @Test
    void autoConfirm_OptimisticLockConflict_DoesNotStopOtherPayments() {
        UUID conflicting = UUID.randomUUID();
        UUID ok = UUID.randomUUID();
        when(repository.findIdsToAutoConfirm(any(), any(), any())).thenReturn(List.of(conflicting, ok));
        when(service.autoConfirm(conflicting))
                .thenThrow(new ObjectOptimisticLockingFailureException("StagePayment", conflicting));
        when(service.autoConfirm(ok)).thenReturn(true);

        int processed = autoConfirmScheduler.autoConfirm();

        assertEquals(1, processed);
        verify(service, times(1)).autoConfirm(conflicting); // not retried in the same run
        verify(service).autoConfirm(ok);
    }

    @Test
    void autoConfirm_Disabled_DoesNothing() {
        properties.getAutoConfirm().setEnabled(false);

        autoConfirmScheduler.run();

        verifyNoInteractions(repository, service);
        verify(valueOps, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void autoConfirm_LockHeld_Skips() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(false);

        autoConfirmScheduler.run();

        verifyNoInteractions(repository, service);
        verify(redis, never()).delete(anyString());
    }

    @Test
    void reminders_UseConfiguredThresholds() {
        UUID due = UUID.randomUUID();
        UUID marked = UUID.randomUUID();
        List<UUID> done = new ArrayList<>();
        properties.getReminders().setDueReminderAfter(Duration.ofDays(2));
        when(repository.findIdsToRemind(
                        eq(StagePaymentStatus.DUE), eq(now().minusDays(2)), eq(now().minusDays(1)), any()))
                .thenAnswer(inv -> remaining(List.of(due), done));
        when(repository.findIdsToRemind(
                        eq(StagePaymentStatus.MARKED_PAID), eq(now().minusDays(3)), eq(now().minusDays(1)), any()))
                .thenAnswer(inv -> remaining(List.of(marked), done));
        when(service.remind(any())).thenAnswer(inv -> done.add(inv.getArgument(0)));

        reminderScheduler.run();

        verify(service).remind(due);
        verify(service).remind(marked);
        verify(redis).delete(PaymentReminderScheduler.LOCK_KEY);
    }

    @Test
    void reminders_SkippedItem_NotCountedAndNotLooping() {
        UUID id = UUID.randomUUID();
        when(repository.findIdsToRemind(any(), any(), any(), any())).thenReturn(List.of(id));
        when(service.remind(id)).thenReturn(false);

        assertEquals(0, reminderScheduler.remind(StagePaymentStatus.DUE));
        verify(service, times(1)).remind(id);
    }

    // ── config validation ───────────────────────────────────────────────

    @Test
    void properties_WarnBeforeNotLessThanAfter_Invalid() {
        properties.getAutoConfirm().setWarnBefore(Duration.ofDays(7));
        assertFalse(properties.isWarnBeforeValid());
        properties.getAutoConfirm().setWarnBefore(Duration.ZERO);
        assertFalse(properties.isWarnBeforeValid());
    }

    @Test
    void properties_ReminderAfterWarning_Invalid() {
        properties.getReminders().setConfirmReminderAfter(Duration.ofDays(6));
        assertFalse(properties.isConfirmReminderValid());

        properties.getAutoConfirm().setEnabled(false);
        assertTrue(properties.isConfirmReminderValid());
    }
}
