package kz.stroycheck.design.kafka;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.config.KafkaConfig;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.entity.DesignFailureCode;
import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.design.entity.DesignMaterial;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignMaterialSource;
import kz.stroycheck.design.entity.DesignStyle;
import kz.stroycheck.design.provider.DesignGenerationException;
import kz.stroycheck.design.provider.DesignImageProvider;
import kz.stroycheck.design.provider.DesignImageProviderRegistry;
import kz.stroycheck.design.provider.GeneratedImage;
import kz.stroycheck.design.provider.SourceImage;
import kz.stroycheck.design.repository.DesignGenerationRepository;
import kz.stroycheck.design.service.DesignGenerationLifecycle;
import kz.stroycheck.design.service.DesignGenerationLifecycle.FinalMaterial;
import kz.stroycheck.design.service.DesignImageNormalizer;
import kz.stroycheck.design.service.DesignNotifier;
import kz.stroycheck.design.service.DesignPromptBuilder;
import kz.stroycheck.design.service.DesignPromptInterpreter;
import kz.stroycheck.design.service.DesignStyleService;
import kz.stroycheck.service.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * The design generation worker (TZ-9, p. 4.7).
 *
 * <p>Paid calls must never be repeated by Kafka: the listener throws nothing. A repeated message finds the
 * generation already captured and returns at once; any error after the capture becomes FAILED with a quota
 * refund and a notification, and the message is acknowledged normally.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = DesignProperties.PREFIX, name = "enabled", havingValue = "true", matchIfMissing = true)
public class DesignGenerationConsumer {

    /** Time kept in reserve before the watchdog limit: no new attempt is started after it. */
    private static final Duration SAFETY_MARGIN = Duration.ofSeconds(30);

    private final DesignGenerationLifecycle lifecycle;
    private final DesignGenerationRepository generationRepository;
    private final DesignStyleService styleService;
    private final DesignPromptInterpreter interpreter;
    private final DesignPromptBuilder promptBuilder;
    private final DesignImageProviderRegistry providerRegistry;
    private final DesignImageNormalizer normalizer;
    private final StorageService storageService;
    private final MinioConfig minioConfig;
    private final DesignNotifier notifier;
    private final DesignProperties properties;
    private final Clock clock;

    @KafkaListener(topics = KafkaConfig.DESIGN_GENERATION_TOPIC, groupId = "stroycheck-group", concurrency = "2")
    public void consume(String message) {
        UUID id;
        try {
            id = UUID.fromString(message.trim());
        } catch (RuntimeException e) {
            log.error("Design generation: a message with a bad id is skipped");
            return;
        }

        try {
            if (!lifecycle.claim(id)) {
                log.info("Design generation {} is already handled, the message is skipped", id);
                return;
            }
        } catch (Exception e) {
            // not captured: the generation stays QUEUED and the watchdog will fail and refund it
            log.error("Design generation {}: cannot capture", id, e);
            return;
        }

        try {
            process(id);
        } catch (DesignGenerationException e) {
            log.warn("Design generation {} failed: {} ({})", id, e.getFailureCode(), e.getMessage());
            fail(id, e.getFailureCode());
        } catch (Throwable t) {
            log.error("Design generation {} failed unexpectedly", id, t);
            fail(id, DesignFailureCode.INTERNAL);
        }
    }

    private void process(UUID id) {
        DesignGeneration generation = generationRepository
                .findById(id)
                .orElseThrow(() -> DesignGenerationException.of(DesignFailureCode.INTERNAL, "Generation not found"));
        // the watchdog fails the generation after processing-timeout counted from started_at; the refund follows,
        // so no paid call may begin after this moment
        Instant startedAt =
                generation.getStartedAt() != null ? generation.getStartedAt().toInstant() : Instant.now(clock);
        Instant deadline =
                startedAt.plus(properties.getWatchdog().getProcessingTimeout()).minus(SAFETY_MARGIN);

        DesignStyle style = styleService.getStyle(generation.getStyleCode());
        Map<DesignMaterialCategory, DesignMaterial> styleMaterials =
                styleService.resolveMaterials(style.getCode(), generation.getRoomType());

        DesignPromptInterpreter.Result wishes =
                interpreter.interpret(style, generation.getRoomType(), styleMaterials, generation.getUserPrompt());

        Map<DesignMaterialCategory, DesignMaterial> finalMaterials = new EnumMap<>(DesignMaterialCategory.class);
        finalMaterials.putAll(styleMaterials);
        finalMaterials.putAll(wishes.replacements());
        List<FinalMaterial> materials = new ArrayList<>();
        finalMaterials.forEach((category, material) -> materials.add(new FinalMaterial(
                category,
                material.getCode(),
                wishes.replacements().containsKey(category)
                        ? DesignMaterialSource.PROMPT
                        : DesignMaterialSource.STYLE)));

        String finalPrompt =
                promptBuilder.build(generation.getRoomType(), style, finalMaterials, wishes.imagePromptEn());

        byte[] sourceBytes = generation.getSourceKey() == null
                ? null
                : storageService.downloadBytes(media(), generation.getSourceKey());
        if (sourceBytes == null || sourceBytes.length == 0) {
            log.error(
                    "Design generation {}: the source photo is missing in the storage (bucket={}, key={})",
                    id,
                    media(),
                    generation.getSourceKey());
            throw DesignGenerationException.of(DesignFailureCode.INTERNAL, "The source photo cannot be read");
        }
        int[] size = normalizer.readSize(sourceBytes);
        SourceImage source = new SourceImage(sourceBytes, "image/jpeg", size[0], size[1]);

        DesignImageProvider provider = providerRegistry.forPlan(generation.getPlan());
        GeneratedImage result = generateWithRetries(provider, source, finalPrompt, deadline);

        String resultKey = "design/" + generation.getUserId() + "/" + id + "/result." + result.extension();
        storageService.putBytes(media(), resultKey, result.bytes(), result.contentType());

        var done = lifecycle.complete(
                id,
                new DesignGenerationLifecycle.Completion(
                        resultKey,
                        result.contentType(),
                        provider.id(),
                        provider.model(),
                        finalPrompt,
                        wishes.notInCatalog(),
                        materials));
        if (done.isPresent()) {
            notifier.notifyDone(done.get());
        } else {
            // the watchdog was faster: the generation is FAILED and refunded, the picture is not needed
            log.warn("Design generation {} was finished by someone else, the result is discarded", id);
            storageService.delete(media(), resultKey);
        }
    }

    /** Own retries on timeouts / 5xx with pauses (3 s, 10 s by default), but not beyond the watchdog limit. */
    GeneratedImage generateWithRetries(
            DesignImageProvider provider, SourceImage source, String prompt, Instant deadline) {
        List<Duration> pauses = properties.getProviderRetryPauses();
        int attempt = 0;
        while (true) {
            try {
                return provider.generate(source, prompt);
            } catch (DesignGenerationException e) {
                if (!e.isRetryable() || attempt >= pauses.size()) {
                    throw e;
                }
                Duration pause = pauses.get(attempt);
                // a retry is a new paid call: it must finish before the watchdog refunds the quota
                if (Instant.now(clock).plus(pause).plus(provider.timeout()).isAfter(deadline)) {
                    log.warn("Image provider {}: no time left for a retry", provider.id());
                    throw e;
                }
                attempt++;
                log.warn("Image provider {} failed, retry {} in {} s", provider.id(), attempt, pause.toSeconds());
                sleep(pause);
            }
        }
    }

    private void fail(UUID id, DesignFailureCode code) {
        try {
            lifecycle.fail(id, code).ifPresent(notifier::notifyFailed);
        } catch (Exception e) {
            // the watchdog will finish the job; nothing may leave the listener
            log.error("Design generation {}: cannot mark as failed, left to the watchdog", id, e);
        }
    }

    private static void sleep(Duration pause) {
        if (pause.isZero() || pause.isNegative()) {
            return;
        }
        try {
            Thread.sleep(pause.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw DesignGenerationException.of(DesignFailureCode.INTERNAL, "Interrupted");
        }
    }

    private String media() {
        return minioConfig.getBuckets().getMedia();
    }
}
