package kz.stroycheck.design.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignFailureCode;
import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.design.entity.DesignGenerationMaterial;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignMaterialSource;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.repository.DesignGenerationMaterialRepository;
import kz.stroycheck.design.repository.DesignGenerationRepository;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Status transitions of a generation (TZ-9, p. 4.7): QUEUED to PROCESSING to DONE, or FAILED with the quota
 * refunded exactly once. Every transition is its own short transaction on a locked row, so the worker, the
 * watchdog and the user never overwrite each other. Notifications are sent by the callers, outside of the
 * transaction: a failing notification must not undo a transition.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DesignGenerationLifecycle {

    private static final Set<DesignGenerationStatus> ACTIVE =
            EnumSet.of(DesignGenerationStatus.QUEUED, DesignGenerationStatus.PROCESSING);

    private final DesignGenerationRepository generationRepository;
    private final DesignGenerationMaterialRepository materialRepository;
    private final DesignPlanService planService;
    private final Clock clock;

    /** What is needed to create a QUEUED generation. */
    public record EnqueueCommand(
            UUID id,
            UUID userId,
            DesignRoomType roomType,
            String styleCode,
            String prompt,
            BigDecimal lengthM,
            BigDecimal widthM,
            BigDecimal heightM,
            String sourceKey,
            UUID sourceGenerationId) {}

    /** A final material of the generation. */
    public record FinalMaterial(DesignMaterialCategory category, String materialCode, DesignMaterialSource source) {}

    /** The result of a successful run. */
    public record Completion(
            String resultKey,
            String resultContentType,
            String provider,
            String providerModel,
            String finalPrompt,
            List<String> notInCatalog,
            List<FinalMaterial> materials) {}

    /**
     * Active limit (409), quota charge (402) and the QUEUED record in one transaction. Any exception rolls the
     * charge back.
     */
    @Transactional
    public DesignGeneration enqueue(EnqueueCommand command) {
        DesignPlanService.PlanInfo plan = planService.currentPlan(command.userId());
        // p. 4.7 order: the active limit (409) first, then the quota (402). The row lock taken first serializes
        // parallel requests of the user, so the count below cannot be outdated.
        planService.lockPeriod(command.userId(), plan);
        if (generationRepository.countByUserIdAndStatusIn(command.userId(), ACTIVE) >= plan.maxActive()) {
            throw new BusinessException(ErrorCode.DESIGN_TOO_MANY_ACTIVE);
        }
        planService.consume(command.userId(), plan);
        DesignGeneration generation = DesignGeneration.builder()
                .id(command.id())
                .userId(command.userId())
                .status(DesignGenerationStatus.QUEUED)
                .plan(plan.plan())
                .quotaPeriodKey(plan.periodKey())
                .styleCode(command.styleCode())
                .roomType(command.roomType())
                .userPrompt(command.prompt())
                .roomLengthM(command.lengthM())
                .roomWidthM(command.widthM())
                .roomHeightM(command.heightM())
                .sourceKey(command.sourceKey())
                .sourceGenerationId(command.sourceGenerationId())
                .createdAt(OffsetDateTime.now(clock))
                .build();
        return generationRepository.save(generation);
    }

    /** Atomic capture by the worker; false means the message was already handled (a Kafka redelivery). */
    @Transactional
    public boolean claim(UUID id) {
        return generationRepository.claimForProcessing(id, OffsetDateTime.now(clock)) == 1;
    }

    /** PROCESSING to DONE; empty when the generation is not PROCESSING any more (the watchdog was faster). */
    @Transactional
    public Optional<DesignGeneration> complete(UUID id, Completion completion) {
        Optional<DesignGeneration> locked = generationRepository.findByIdForUpdate(id);
        if (locked.isEmpty() || locked.get().getStatus() != DesignGenerationStatus.PROCESSING) {
            return Optional.empty();
        }
        DesignGeneration generation = locked.get();
        generation.setStatus(DesignGenerationStatus.DONE);
        generation.setResultKey(completion.resultKey());
        generation.setResultContentType(completion.resultContentType());
        generation.setProvider(completion.provider());
        generation.setProviderModel(completion.providerModel());
        generation.setFinalPrompt(completion.finalPrompt());
        generation.setNotInCatalog(completion.notInCatalog());
        generation.setFinishedAt(OffsetDateTime.now(clock));
        generationRepository.save(generation);
        materialRepository.saveAll(completion.materials().stream()
                .map(m -> DesignGenerationMaterial.builder()
                        .generationId(id)
                        .category(m.category())
                        .materialCode(m.materialCode())
                        .source(m.source())
                        .build())
                .toList());
        return Optional.of(generation);
    }

    /**
     * QUEUED or PROCESSING to FAILED and the quota refund (once). Empty when the generation is already final.
     */
    @Transactional
    public Optional<DesignGeneration> fail(UUID id, DesignFailureCode code) {
        return generationRepository
                .findByIdForUpdate(id)
                .filter(g -> ACTIVE.contains(g.getStatus()))
                .map(g -> markFailed(g, code));
    }

    /** The watchdog: fails the generation only if it is still stuck (the worker may have finished meanwhile). */
    @Transactional
    public Optional<DesignGeneration> failIfStuck(
            UUID id, OffsetDateTime processingBefore, OffsetDateTime queuedBefore) {
        return generationRepository
                .findByIdForUpdate(id)
                .filter(g -> isStuck(g, processingBefore, queuedBefore))
                .map(g -> markFailed(g, DesignFailureCode.TIMEOUT));
    }

    static boolean isStuck(DesignGeneration g, OffsetDateTime processingBefore, OffsetDateTime queuedBefore) {
        return switch (g.getStatus()) {
            case PROCESSING -> g.getStartedAt() != null && g.getStartedAt().isBefore(processingBefore);
            case QUEUED -> g.getCreatedAt().isBefore(queuedBefore);
            default -> false;
        };
    }

    private DesignGeneration markFailed(DesignGeneration g, DesignFailureCode code) {
        g.setStatus(DesignGenerationStatus.FAILED);
        g.setErrorCode(code.name());
        g.setErrorMessage(code.getUserMessage());
        g.setFinishedAt(OffsetDateTime.now(clock));
        if (!g.isQuotaRefunded()) {
            g.setQuotaRefunded(true);
            planService.refund(g.getUserId(), g.getQuotaPeriodKey());
        }
        log.info("Design generation {} failed: {}", g.getId(), code);
        return generationRepository.save(g);
    }
}
