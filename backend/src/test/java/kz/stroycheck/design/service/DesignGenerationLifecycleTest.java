package kz.stroycheck.design.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.design.DesignTestSupport;
import kz.stroycheck.design.entity.DesignFailureCode;
import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.design.entity.DesignGenerationMaterial;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignMaterialSource;
import kz.stroycheck.design.entity.DesignPlan;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.repository.DesignGenerationMaterialRepository;
import kz.stroycheck.design.repository.DesignGenerationRepository;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DesignGenerationLifecycleTest {

    private static final String NOW = "2026-11-28T05:00:00Z";

    @Mock
    private DesignGenerationRepository generationRepository;

    @Mock
    private DesignGenerationMaterialRepository materialRepository;

    @Mock
    private DesignPlanService planService;

    private DesignGenerationLifecycle lifecycle;
    private final UUID userId = UUID.randomUUID();
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        Clock clock = DesignTestSupport.clockAt(NOW);
        lifecycle = new DesignGenerationLifecycle(generationRepository, materialRepository, planService, clock);
    }

    private DesignPlanService.PlanInfo freePlan() {
        return new DesignPlanService.PlanInfo(
                DesignPlan.FREE, null, "FREE:2026-11", 3, 1, OffsetDateTime.parse("2026-12-01T00:00:00+05:00"), null);
    }

    private DesignGenerationLifecycle.EnqueueCommand command() {
        return new DesignGenerationLifecycle.EnqueueCommand(
                id,
                userId,
                DesignRoomType.LIVING,
                "SCANDI",
                "wish",
                new BigDecimal("5.20"),
                new BigDecimal("3.80"),
                new BigDecimal("2.70"),
                "design/key/source.jpg",
                null);
    }

    private DesignGeneration generation(DesignGenerationStatus status) {
        return DesignGeneration.builder()
                .id(id)
                .userId(userId)
                .status(status)
                .plan(DesignPlan.FREE)
                .quotaPeriodKey("FREE:2026-11")
                .styleCode("SCANDI")
                .roomType(DesignRoomType.LIVING)
                .createdAt(OffsetDateTime.parse(NOW).minusMinutes(1))
                .build();
    }

    // ── enqueue ──────────────────────────────────────────────────────────────────────

    @Test
    void enqueue_chargesTheQuotaAndSavesQueuedWithThePeriodKey() {
        when(planService.currentPlan(userId)).thenReturn(freePlan());
        when(generationRepository.countByUserIdAndStatusIn(eq(userId), any())).thenReturn(0L);
        when(generationRepository.save(any(DesignGeneration.class))).thenAnswer(i -> i.getArgument(0));

        DesignGeneration saved = lifecycle.enqueue(command());

        var order = inOrder(planService, generationRepository);
        order.verify(planService).lockPeriod(userId, freePlan());
        order.verify(generationRepository).countByUserIdAndStatusIn(eq(userId), any());
        order.verify(planService).consume(userId, freePlan());
        assertEquals(DesignGenerationStatus.QUEUED, saved.getStatus());
        assertEquals(DesignPlan.FREE, saved.getPlan());
        assertEquals("FREE:2026-11", saved.getQuotaPeriodKey());
        assertFalse(saved.isQuotaRefunded());
        assertEquals(OffsetDateTime.parse(NOW), saved.getCreatedAt());
        assertEquals("design/key/source.jpg", saved.getSourceKey());
    }

    @Test
    void enqueue_quotaExhausted_savesNothing() {
        when(planService.currentPlan(userId)).thenReturn(freePlan());
        when(generationRepository.countByUserIdAndStatusIn(eq(userId), any())).thenReturn(0L);
        doThrow(new BusinessException(ErrorCode.DESIGN_QUOTA_EXCEEDED))
                .when(planService)
                .consume(any(), any());

        BusinessException ex = assertThrows(BusinessException.class, () -> lifecycle.enqueue(command()));

        assertEquals(ErrorCode.DESIGN_QUOTA_EXCEEDED, ex.getErrorCode());
        verify(generationRepository, never()).save(any());
    }

    @Test
    void enqueue_tooManyActive_isDesign005_theChargeRollsBackWithTheTransaction() {
        when(planService.currentPlan(userId)).thenReturn(freePlan());
        when(generationRepository.countByUserIdAndStatusIn(eq(userId), any())).thenReturn(1L);

        BusinessException ex = assertThrows(BusinessException.class, () -> lifecycle.enqueue(command()));

        assertEquals(ErrorCode.DESIGN_TOO_MANY_ACTIVE, ex.getErrorCode());
        verify(generationRepository, never()).save(any());
        verify(planService, never()).consume(any(), any());
    }

    @Test
    void enqueue_quotaExhaustedAndAGenerationActive_is409_not402() {
        when(planService.currentPlan(userId)).thenReturn(freePlan());
        when(generationRepository.countByUserIdAndStatusIn(eq(userId), any())).thenReturn(1L);
        // the quota would also refuse, but the active limit is checked first (TZ p. 4.7)
        lenient()
                .doThrow(new BusinessException(ErrorCode.DESIGN_QUOTA_EXCEEDED))
                .when(planService)
                .consume(any(), any());

        BusinessException ex = assertThrows(BusinessException.class, () -> lifecycle.enqueue(command()));

        assertEquals(ErrorCode.DESIGN_TOO_MANY_ACTIVE, ex.getErrorCode());
    }

    @Test
    void enqueue_proAllowsTwoActive() {
        DesignPlanService.PlanInfo pro = new DesignPlanService.PlanInfo(
                DesignPlan.PRO,
                UUID.randomUUID(),
                "PRO:x",
                50,
                2,
                OffsetDateTime.parse(NOW).plusDays(20),
                null);
        when(planService.currentPlan(userId)).thenReturn(pro);
        when(generationRepository.countByUserIdAndStatusIn(eq(userId), any())).thenReturn(1L, 2L);
        when(generationRepository.save(any(DesignGeneration.class))).thenAnswer(i -> i.getArgument(0));

        assertEquals(DesignPlan.PRO, lifecycle.enqueue(command()).getPlan());
        assertThrows(BusinessException.class, () -> lifecycle.enqueue(command()));
    }

    // ── claim ────────────────────────────────────────────────────────────────────────

    @Test
    void claim_firstMessageWins_redeliveryGetsFalse() {
        when(generationRepository.claimForProcessing(eq(id), any())).thenReturn(1, 0);

        assertTrue(lifecycle.claim(id));
        assertFalse(lifecycle.claim(id));
    }

    // ── complete ─────────────────────────────────────────────────────────────────────

    private DesignGenerationLifecycle.Completion completion() {
        return new DesignGenerationLifecycle.Completion(
                "design/k/result.jpg",
                "image/jpeg",
                "stub",
                "stub",
                "final prompt",
                List.of("мраморная столешница"),
                List.of(
                        new DesignGenerationLifecycle.FinalMaterial(
                                DesignMaterialCategory.FLOOR, "FLOOR_A", DesignMaterialSource.PROMPT),
                        new DesignGenerationLifecycle.FinalMaterial(
                                DesignMaterialCategory.WALLS, "WALLS_A", DesignMaterialSource.STYLE)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void complete_fromProcessing_savesResultAndMaterials() {
        DesignGeneration g = generation(DesignGenerationStatus.PROCESSING);
        when(generationRepository.findByIdForUpdate(id)).thenReturn(Optional.of(g));

        Optional<DesignGeneration> done = lifecycle.complete(id, completion());

        assertTrue(done.isPresent());
        assertEquals(DesignGenerationStatus.DONE, g.getStatus());
        assertEquals("design/k/result.jpg", g.getResultKey());
        assertEquals("final prompt", g.getFinalPrompt());
        assertEquals(List.of("мраморная столешница"), g.getNotInCatalog());
        assertEquals(OffsetDateTime.parse(NOW), g.getFinishedAt());
        ArgumentCaptor<List<DesignGenerationMaterial>> rows = ArgumentCaptor.forClass(List.class);
        verify(materialRepository).saveAll(rows.capture());
        assertEquals(2, rows.getValue().size());
        assertEquals(DesignMaterialSource.PROMPT, rows.getValue().get(0).getSource());
    }

    @Test
    void complete_afterTheWatchdogFailedIt_changesNothing() {
        DesignGeneration g = generation(DesignGenerationStatus.FAILED);
        when(generationRepository.findByIdForUpdate(id)).thenReturn(Optional.of(g));

        assertTrue(lifecycle.complete(id, completion()).isEmpty());

        assertEquals(DesignGenerationStatus.FAILED, g.getStatus());
        verify(materialRepository, never()).saveAll(any());
    }

    // ── fail ─────────────────────────────────────────────────────────────────────────

    @Test
    void fail_refundsTheQuotaToTheChargedPeriodExactlyOnce() {
        DesignGeneration g = generation(DesignGenerationStatus.PROCESSING);
        g.setQuotaPeriodKey("PRO:abc");
        when(generationRepository.findByIdForUpdate(id)).thenReturn(Optional.of(g));
        when(generationRepository.save(any(DesignGeneration.class))).thenAnswer(i -> i.getArgument(0));

        Optional<DesignGeneration> first = lifecycle.fail(id, DesignFailureCode.PROVIDER_UNAVAILABLE);
        Optional<DesignGeneration> second = lifecycle.fail(id, DesignFailureCode.TIMEOUT);

        assertTrue(first.isPresent());
        assertTrue(second.isEmpty(), "an already FAILED generation is not touched again");
        verify(planService, times(1)).refund(userId, "PRO:abc");
        assertEquals("PROVIDER_UNAVAILABLE", g.getErrorCode());
        assertEquals(DesignFailureCode.PROVIDER_UNAVAILABLE.getUserMessage(), g.getErrorMessage());
        assertTrue(g.isQuotaRefunded());
    }

    @Test
    void fail_whenAlreadyRefunded_doesNotRefundAgain() {
        DesignGeneration g = generation(DesignGenerationStatus.QUEUED);
        g.setQuotaRefunded(true);
        when(generationRepository.findByIdForUpdate(id)).thenReturn(Optional.of(g));
        when(generationRepository.save(any(DesignGeneration.class))).thenAnswer(i -> i.getArgument(0));

        lifecycle.fail(id, DesignFailureCode.INTERNAL);

        verify(planService, never()).refund(any(), any());
    }

    @Test
    void fail_doneGeneration_isNotTouched() {
        DesignGeneration g = generation(DesignGenerationStatus.DONE);
        when(generationRepository.findByIdForUpdate(id)).thenReturn(Optional.of(g));

        assertTrue(lifecycle.fail(id, DesignFailureCode.INTERNAL).isEmpty());

        verify(planService, never()).refund(any(), any());
        assertEquals(DesignGenerationStatus.DONE, g.getStatus());
    }

    @Test
    void fail_unknownGeneration_isEmpty() {
        when(generationRepository.findByIdForUpdate(id)).thenReturn(Optional.empty());

        assertTrue(lifecycle.fail(id, DesignFailureCode.INTERNAL).isEmpty());
    }

    // ── watchdog transition ──────────────────────────────────────────────────────────

    @Test
    void failIfStuck_longProcessing_timesOutAndRefunds() {
        OffsetDateTime now = OffsetDateTime.parse(NOW);
        DesignGeneration g = generation(DesignGenerationStatus.PROCESSING);
        g.setStartedAt(now.minusMinutes(6));
        when(generationRepository.findByIdForUpdate(id)).thenReturn(Optional.of(g));
        when(generationRepository.save(any(DesignGeneration.class))).thenAnswer(i -> i.getArgument(0));

        Optional<DesignGeneration> result = lifecycle.failIfStuck(id, now.minusMinutes(5), now.minusMinutes(15));

        assertTrue(result.isPresent());
        assertEquals("TIMEOUT", g.getErrorCode());
        verify(planService).refund(userId, "FREE:2026-11");
    }

    @Test
    void failIfStuck_finishedMeanwhile_isLeftAlone() {
        OffsetDateTime now = OffsetDateTime.parse(NOW);
        DesignGeneration g = generation(DesignGenerationStatus.DONE);
        when(generationRepository.findByIdForUpdate(id)).thenReturn(Optional.of(g));

        assertTrue(lifecycle
                .failIfStuck(id, now.minusMinutes(5), now.minusMinutes(15))
                .isEmpty());
        verify(planService, never()).refund(any(), any());
    }

    @Test
    void isStuck_boundaries() {
        OffsetDateTime now = OffsetDateTime.parse(NOW);
        OffsetDateTime processingBefore = now.minusMinutes(5);
        OffsetDateTime queuedBefore = now.minusMinutes(15);

        DesignGeneration processing = generation(DesignGenerationStatus.PROCESSING);
        processing.setStartedAt(now.minusMinutes(4));
        assertFalse(DesignGenerationLifecycle.isStuck(processing, processingBefore, queuedBefore));
        processing.setStartedAt(now.minusMinutes(5).minusSeconds(1));
        assertTrue(DesignGenerationLifecycle.isStuck(processing, processingBefore, queuedBefore));

        DesignGeneration queued = generation(DesignGenerationStatus.QUEUED);
        queued.setCreatedAt(now.minusMinutes(14));
        assertFalse(DesignGenerationLifecycle.isStuck(queued, processingBefore, queuedBefore));
        queued.setCreatedAt(now.minusMinutes(16));
        assertTrue(DesignGenerationLifecycle.isStuck(queued, processingBefore, queuedBefore));

        assertFalse(DesignGenerationLifecycle.isStuck(
                generation(DesignGenerationStatus.DONE), processingBefore, queuedBefore));
    }
}
