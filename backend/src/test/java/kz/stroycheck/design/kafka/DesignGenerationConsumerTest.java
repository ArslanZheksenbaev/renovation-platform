package kz.stroycheck.design.kafka;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.design.DesignTestSupport;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.entity.DesignFailureCode;
import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignMaterial;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignMaterialSource;
import kz.stroycheck.design.entity.DesignPlan;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.entity.DesignStyle;
import kz.stroycheck.design.provider.DesignGenerationException;
import kz.stroycheck.design.provider.DesignImageProvider;
import kz.stroycheck.design.provider.DesignImageProviderRegistry;
import kz.stroycheck.design.provider.GeneratedImage;
import kz.stroycheck.design.provider.SourceImage;
import kz.stroycheck.design.repository.DesignGenerationRepository;
import kz.stroycheck.design.service.DesignGenerationLifecycle;
import kz.stroycheck.design.service.DesignImageNormalizer;
import kz.stroycheck.design.service.DesignNotifier;
import kz.stroycheck.design.service.DesignPromptBuilder;
import kz.stroycheck.design.service.DesignPromptInterpreter;
import kz.stroycheck.design.service.DesignStyleService;
import kz.stroycheck.service.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DesignGenerationConsumerTest {

    private static final String MEDIA = "stroycheck-media";

    @Mock
    private DesignGenerationLifecycle lifecycle;

    @Mock
    private DesignGenerationRepository generationRepository;

    @Mock
    private DesignStyleService styleService;

    @Mock
    private DesignPromptInterpreter interpreter;

    @Mock
    private DesignPromptBuilder promptBuilder;

    @Mock
    private DesignImageProviderRegistry registry;

    @Mock
    private DesignImageNormalizer normalizer;

    @Mock
    private StorageService storageService;

    @Mock
    private DesignNotifier notifier;

    @Mock
    private DesignImageProvider provider;

    private DesignGenerationConsumer consumer;
    private final UUID id = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private DesignGeneration generation;
    private DesignStyle style;

    private static DesignMaterial material(String code, DesignMaterialCategory category) {
        return DesignMaterial.builder()
                .code(code)
                .category(category)
                .nameRu(code)
                .promptEn("p " + code)
                .unit("M2")
                .build();
    }

    @BeforeEach
    void setUp() {
        DesignProperties properties = DesignTestSupport.properties();
        Clock clock = DesignTestSupport.clockAt("2026-11-28T05:00:00Z");
        consumer = new DesignGenerationConsumer(
                lifecycle,
                generationRepository,
                styleService,
                interpreter,
                promptBuilder,
                registry,
                normalizer,
                storageService,
                new MinioConfig(),
                notifier,
                properties,
                clock);
        generation = DesignGeneration.builder()
                .id(id)
                .userId(userId)
                .status(DesignGenerationStatus.PROCESSING)
                .plan(DesignPlan.PRO)
                .quotaPeriodKey("PRO:x")
                .styleCode("SCANDI")
                .roomType(DesignRoomType.LIVING)
                .userPrompt("чёрный пол")
                .roomLengthM(new BigDecimal("5.00"))
                .roomWidthM(new BigDecimal("4.00"))
                .roomHeightM(new BigDecimal("2.70"))
                .sourceKey("design/u/g/source.jpg")
                .createdAt(OffsetDateTime.parse("2026-11-28T04:59:00Z"))
                .build();
        style = DesignStyle.builder()
                .code("SCANDI")
                .nameRu("Скандинавский")
                .descriptionRu("d")
                .promptEn("p")
                .build();
    }

    /** The happy path up to the provider call; individual tests change what they need. */
    private void stubPipeline() {
        when(lifecycle.claim(id)).thenReturn(true);
        when(generationRepository.findById(id)).thenReturn(Optional.of(generation));
        when(styleService.getStyle("SCANDI")).thenReturn(style);
        Map<DesignMaterialCategory, DesignMaterial> styleMaterials = new EnumMap<>(DesignMaterialCategory.class);
        styleMaterials.put(DesignMaterialCategory.FLOOR, material("FLOOR_OAK", DesignMaterialCategory.FLOOR));
        styleMaterials.put(DesignMaterialCategory.WALLS, material("WALLS_WHITE", DesignMaterialCategory.WALLS));
        when(styleService.resolveMaterials("SCANDI", DesignRoomType.LIVING)).thenReturn(styleMaterials);
        Map<DesignMaterialCategory, DesignMaterial> replacements = new EnumMap<>(DesignMaterialCategory.class);
        replacements.put(DesignMaterialCategory.FLOOR, material("FLOOR_BLACK", DesignMaterialCategory.FLOOR));
        when(interpreter.interpret(any(), any(), any(), eq("чёрный пол")))
                .thenReturn(new DesignPromptInterpreter.Result(replacements, List.of("столешница"), "add a sofa"));
        when(promptBuilder.build(any(), any(), any(), eq("add a sofa"))).thenReturn("FINAL PROMPT");
        when(storageService.downloadBytes(MEDIA, "design/u/g/source.jpg")).thenReturn(new byte[] {1, 2, 3});
        when(normalizer.readSize(any())).thenReturn(new int[] {800, 600});
        when(registry.forPlan(DesignPlan.PRO)).thenReturn(provider);
        lenient().when(provider.id()).thenReturn("bfl-kontext-pro");
        lenient().when(provider.model()).thenReturn("flux-kontext-pro");
    }

    private GeneratedImage image() {
        return new GeneratedImage(new byte[] {9, 9}, "image/jpeg");
    }

    @Test
    void success_storesResult_completesWithMaterials_andNotifies() {
        stubPipeline();
        when(provider.generate(any(), eq("FINAL PROMPT"))).thenReturn(image());
        DesignGeneration done = DesignGeneration.builder().id(id).userId(userId).build();
        when(lifecycle.complete(eq(id), any())).thenReturn(Optional.of(done));

        consumer.consume(id.toString());

        String resultKey = "design/" + userId + "/" + id + "/result.jpg";
        verify(storageService).putBytes(MEDIA, resultKey, new byte[] {9, 9}, "image/jpeg");
        ArgumentCaptor<DesignGenerationLifecycle.Completion> completion =
                ArgumentCaptor.forClass(DesignGenerationLifecycle.Completion.class);
        verify(lifecycle).complete(eq(id), completion.capture());
        DesignGenerationLifecycle.Completion c = completion.getValue();
        assertEquals(resultKey, c.resultKey());
        assertEquals("bfl-kontext-pro", c.provider());
        assertEquals("flux-kontext-pro", c.providerModel());
        assertEquals("FINAL PROMPT", c.finalPrompt());
        assertEquals(List.of("столешница"), c.notInCatalog());
        assertEquals(2, c.materials().size());
        assertEquals(
                DesignMaterialSource.PROMPT,
                c.materials().stream()
                        .filter(m -> m.category() == DesignMaterialCategory.FLOOR)
                        .findFirst()
                        .orElseThrow()
                        .source());
        assertEquals(
                "FLOOR_BLACK",
                c.materials().stream()
                        .filter(m -> m.category() == DesignMaterialCategory.FLOOR)
                        .findFirst()
                        .orElseThrow()
                        .materialCode());
        assertEquals(
                DesignMaterialSource.STYLE,
                c.materials().stream()
                        .filter(m -> m.category() == DesignMaterialCategory.WALLS)
                        .findFirst()
                        .orElseThrow()
                        .source());
        verify(notifier).notifyDone(done);
        verify(lifecycle, never()).fail(any(), any());
    }

    @Test
    void sourceSentToTheProvider_isTheStoredJpegWithItsSize() {
        stubPipeline();
        when(provider.generate(any(), anyString())).thenReturn(image());
        when(lifecycle.complete(eq(id), any())).thenReturn(Optional.empty());

        consumer.consume(id.toString());

        ArgumentCaptor<SourceImage> source = ArgumentCaptor.forClass(SourceImage.class);
        verify(provider).generate(source.capture(), eq("FINAL PROMPT"));
        assertArrayEquals(new byte[] {1, 2, 3}, source.getValue().bytes());
        assertEquals("image/jpeg", source.getValue().contentType());
        assertEquals(800, source.getValue().width());
        assertEquals(600, source.getValue().height());
    }

    @Test
    void repeatedMessage_neverCallsThePaidProvider() {
        when(lifecycle.claim(id)).thenReturn(false);

        consumer.consume(id.toString());

        verifyNoInteractions(provider, interpreter, registry, storageService, notifier, generationRepository);
        verify(lifecycle, never()).fail(any(), any());
    }

    @Test
    void providerFailure_afterRetries_failsWithRefundAndNotification_withoutThrowing() {
        stubPipeline();
        when(provider.generate(any(), anyString()))
                .thenThrow(new DesignGenerationException(DesignFailureCode.PROVIDER_UNAVAILABLE, "503", true));
        DesignGeneration failed =
                DesignGeneration.builder().id(id).userId(userId).build();
        when(lifecycle.fail(id, DesignFailureCode.PROVIDER_UNAVAILABLE)).thenReturn(Optional.of(failed));

        assertDoesNotThrow(() -> consumer.consume(id.toString()));

        verify(provider, times(3)).generate(any(), anyString()); // the first call and two retries
        verify(lifecycle).fail(id, DesignFailureCode.PROVIDER_UNAVAILABLE);
        verify(notifier).notifyFailed(failed);
        verify(notifier, never()).notifyDone(any());
        verify(lifecycle, never()).complete(any(), any());
    }

    @Test
    void retryableFailureThenSuccess_isDone() {
        stubPipeline();
        when(provider.generate(any(), anyString()))
                .thenThrow(new DesignGenerationException(DesignFailureCode.PROVIDER_UNAVAILABLE, "429", true))
                .thenReturn(image());
        when(lifecycle.complete(eq(id), any())).thenReturn(Optional.of(generation));

        consumer.consume(id.toString());

        verify(provider, times(2)).generate(any(), anyString());
        verify(notifier).notifyDone(generation);
    }

    @Test
    void missingSourceObject_failsInternally_insteadOfAnNpe() {
        when(lifecycle.claim(id)).thenReturn(true);
        when(generationRepository.findById(id)).thenReturn(Optional.of(generation));
        when(styleService.getStyle("SCANDI")).thenReturn(style);
        when(styleService.resolveMaterials(any(), any())).thenReturn(new EnumMap<>(DesignMaterialCategory.class));
        when(interpreter.interpret(any(), any(), any(), any())).thenReturn(DesignPromptInterpreter.Result.empty());
        when(storageService.downloadBytes(MEDIA, "design/u/g/source.jpg")).thenReturn(null);
        when(lifecycle.fail(id, DesignFailureCode.INTERNAL)).thenReturn(Optional.of(generation));

        assertDoesNotThrow(() -> consumer.consume(id.toString()));

        verifyNoInteractions(provider);
        verify(notifier).notifyFailed(generation);
    }

    @Test
    void thirdAttemptDoesNotStart_whenItCannotFinishBeforeTheWatchdogLimit() {
        // processing-timeout 5 min, margin 30 s: nothing may start after started_at + 270 s
        MovingClock moving = new MovingClock(java.time.Instant.parse("2026-11-28T05:00:00Z"));
        generation.setStartedAt(OffsetDateTime.parse("2026-11-28T05:00:00Z"));
        stubPipeline();
        when(provider.timeout()).thenReturn(Duration.ofSeconds(120));
        DesignProperties properties = DesignTestSupport.properties();
        consumer = new DesignGenerationConsumer(
                lifecycle,
                generationRepository,
                styleService,
                interpreter,
                promptBuilder,
                registry,
                normalizer,
                storageService,
                new MinioConfig(),
                notifier,
                properties,
                moving);
        when(provider.generate(any(), anyString())).thenAnswer(i -> {
            moving.advance(Duration.ofSeconds(120)); // every attempt takes the whole provider timeout
            throw new DesignGenerationException(DesignFailureCode.PROVIDER_UNAVAILABLE, "429", true);
        });
        when(lifecycle.fail(id, DesignFailureCode.PROVIDER_UNAVAILABLE)).thenReturn(Optional.of(generation));

        consumer.consume(id.toString());

        // attempt 1 ends at 120 s, retry 1 fits (120 + 120 <= 270) and ends at 240 s, retry 2 does not (240 + 120 >
        // 270)
        verify(provider, times(2)).generate(any(), anyString());
    }

    /** A clock the test moves by hand. */
    private static final class MovingClock extends Clock {
        private java.time.Instant now;

        MovingClock(java.time.Instant now) {
            this.now = now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public java.time.ZoneId getZone() {
            return java.time.ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public java.time.Instant instant() {
            return now;
        }
    }

    @Test
    void nonRetryableFailure_isNotRepeated() {
        stubPipeline();
        when(provider.generate(any(), anyString()))
                .thenThrow(DesignGenerationException.of(DesignFailureCode.CONTENT_REJECTED, "moderated"));
        when(lifecycle.fail(id, DesignFailureCode.CONTENT_REJECTED)).thenReturn(Optional.of(generation));

        consumer.consume(id.toString());

        verify(provider, times(1)).generate(any(), anyString());
        verify(notifier).notifyFailed(generation);
    }

    @Test
    void retriesStop_whenThePauseWouldGoBeyondTheWatchdogDeadline() {
        stubPipeline();
        // the watchdog limit is 5 minutes, minus a safety margin; a 10-minute pause does not fit
        DesignProperties properties = DesignTestSupport.properties();
        properties.setProviderRetryPauses(List.of(Duration.ofMinutes(10)));
        consumer = new DesignGenerationConsumer(
                lifecycle,
                generationRepository,
                styleService,
                interpreter,
                promptBuilder,
                registry,
                normalizer,
                storageService,
                new MinioConfig(),
                notifier,
                properties,
                DesignTestSupport.clockAt("2026-11-28T05:00:00Z"));
        when(provider.generate(any(), anyString()))
                .thenThrow(new DesignGenerationException(DesignFailureCode.PROVIDER_UNAVAILABLE, "503", true));
        when(lifecycle.fail(id, DesignFailureCode.PROVIDER_UNAVAILABLE)).thenReturn(Optional.empty());

        consumer.consume(id.toString());

        verify(provider, times(1)).generate(any(), anyString());
    }

    @Test
    void rejectedPrompt_failsWithoutCallingTheProvider() {
        when(lifecycle.claim(id)).thenReturn(true);
        when(generationRepository.findById(id)).thenReturn(Optional.of(generation));
        when(styleService.getStyle("SCANDI")).thenReturn(style);
        when(styleService.resolveMaterials(any(), any())).thenReturn(new EnumMap<>(DesignMaterialCategory.class));
        when(interpreter.interpret(any(), any(), any(), any()))
                .thenThrow(DesignGenerationException.of(DesignFailureCode.PROMPT_REJECTED, "no"));
        when(lifecycle.fail(id, DesignFailureCode.PROMPT_REJECTED)).thenReturn(Optional.of(generation));

        consumer.consume(id.toString());

        verifyNoInteractions(provider);
        verify(notifier).notifyFailed(generation);
    }

    @Test
    void unexpectedException_becomesInternalFailure_andDoesNotEscape() {
        stubPipeline();
        when(provider.generate(any(), anyString())).thenThrow(new IllegalStateException("boom"));
        when(lifecycle.fail(id, DesignFailureCode.INTERNAL)).thenReturn(Optional.of(generation));

        assertDoesNotThrow(() -> consumer.consume(id.toString()));

        verify(lifecycle).fail(id, DesignFailureCode.INTERNAL);
        verify(provider, times(1)).generate(any(), anyString());
    }

    @Test
    void resultUploadFailure_isInternalFailure() {
        stubPipeline();
        when(provider.generate(any(), anyString())).thenReturn(image());
        doThrow(new IllegalStateException("minio down")).when(storageService).putBytes(any(), any(), any(), any());
        when(lifecycle.fail(id, DesignFailureCode.INTERNAL)).thenReturn(Optional.of(generation));

        assertDoesNotThrow(() -> consumer.consume(id.toString()));

        verify(lifecycle, never()).complete(any(), any());
        verify(notifier).notifyFailed(generation);
    }

    @Test
    void watchdogWasFaster_theResultIsDiscarded_andNoSuccessNotification() {
        stubPipeline();
        when(provider.generate(any(), anyString())).thenReturn(image());
        when(lifecycle.complete(eq(id), any())).thenReturn(Optional.empty());

        consumer.consume(id.toString());

        verify(storageService).delete(MEDIA, "design/" + userId + "/" + id + "/result.jpg");
        verify(notifier, never()).notifyDone(any());
        verify(lifecycle, never()).fail(any(), any());
    }

    @Test
    void failingToMarkFailed_doesNotEscapeEither() {
        stubPipeline();
        when(provider.generate(any(), anyString())).thenThrow(new IllegalStateException("boom"));
        when(lifecycle.fail(any(), any())).thenThrow(new IllegalStateException("db down"));

        assertDoesNotThrow(() -> consumer.consume(id.toString()));
    }

    @Test
    void claimFailure_doesNotEscape_andCallsNothing() {
        when(lifecycle.claim(id)).thenThrow(new IllegalStateException("db down"));

        assertDoesNotThrow(() -> consumer.consume(id.toString()));

        verifyNoInteractions(provider, notifier);
    }

    @Test
    void badMessage_isSkipped() {
        assertDoesNotThrow(() -> consumer.consume("not-a-uuid"));

        verifyNoInteractions(lifecycle, provider);
    }

    @Test
    void generationDeletedAfterClaim_failsInternally() {
        when(lifecycle.claim(id)).thenReturn(true);
        when(generationRepository.findById(id)).thenReturn(Optional.empty());
        when(lifecycle.fail(id, DesignFailureCode.INTERNAL)).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> consumer.consume(id.toString()));

        verify(lifecycle).fail(id, DesignFailureCode.INTERNAL);
        verify(notifier, never()).notifyFailed(any());
    }
}
