package kz.stroycheck.design.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.KafkaConfig;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.design.DesignTestSupport;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.dto.DesignGenerationDto;
import kz.stroycheck.design.entity.DesignFailureCode;
import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.design.entity.DesignGenerationMaterial;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignMaterial;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.entity.DesignMaterialSource;
import kz.stroycheck.design.entity.DesignPlan;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.entity.DesignStyle;
import kz.stroycheck.design.repository.DesignGenerationMaterialRepository;
import kz.stroycheck.design.repository.DesignGenerationRepository;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.security.AuthRateLimiter;
import kz.stroycheck.service.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class DesignGenerationServiceTest {

    private static final String MEDIA = "stroycheck-media";

    @Mock
    private DesignGenerationRepository generationRepository;

    @Mock
    private DesignGenerationMaterialRepository materialRepository;

    @Mock
    private DesignGenerationLifecycle lifecycle;

    @Mock
    private DesignStyleService styleService;

    @Mock
    private DesignImageNormalizer normalizer;

    @Mock
    private StorageService storageService;

    @Mock
    private AuthRateLimiter rateLimiter;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Mock
    private DesignNotifier notifier;

    private DesignProperties properties;
    private DesignGenerationService service;
    private final UUID userId = UUID.randomUUID();
    private final byte[] normalized = {7, 7, 7};
    private final MockMultipartFile photo = new MockMultipartFile("photo", "room.jpg", "image/jpeg", new byte[] {1, 2});

    @BeforeEach
    void setUp() {
        properties = DesignTestSupport.properties();
        service = new DesignGenerationService(
                properties,
                generationRepository,
                materialRepository,
                lifecycle,
                styleService,
                normalizer,
                storageService,
                new MinioConfig(),
                rateLimiter,
                kafkaTemplate,
                notifier);
    }

    private void stubValidStyle() {
        when(styleService.requireActiveStyle("SCANDI"))
                .thenReturn(DesignStyle.builder()
                        .code("SCANDI")
                        .nameRu("Скандинавский")
                        .descriptionRu("d")
                        .promptEn("p")
                        .build());
    }

    private void stubEnqueue() {
        when(lifecycle.enqueue(any())).thenAnswer(i -> {
            DesignGenerationLifecycle.EnqueueCommand c = i.getArgument(0);
            return DesignGeneration.builder()
                    .id(c.id())
                    .userId(c.userId())
                    .status(DesignGenerationStatus.QUEUED)
                    .plan(DesignPlan.FREE)
                    .quotaPeriodKey("FREE:2026-11")
                    .styleCode(c.styleCode())
                    .roomType(c.roomType())
                    .userPrompt(c.prompt())
                    .roomLengthM(c.lengthM())
                    .roomWidthM(c.widthM())
                    .roomHeightM(c.heightM())
                    .sourceKey(c.sourceKey())
                    .sourceGenerationId(c.sourceGenerationId())
                    .createdAt(OffsetDateTime.parse("2026-11-28T05:00:00Z"))
                    .build();
        });
        lenient().when(styleService.styleNames()).thenReturn(Map.of("SCANDI", "Скандинавский"));
        lenient().when(storageService.getPresignedUrl(eq(MEDIA), anyString())).thenReturn("https://signed");
    }

    private DesignGenerationService.CreateCommand command(
            String roomType, String length, String width, String height, String prompt) {
        return new DesignGenerationService.CreateCommand(
                photo,
                null,
                roomType,
                "SCANDI",
                new BigDecimal(length),
                new BigDecimal(width),
                new BigDecimal(height),
                prompt);
    }

    private DesignGenerationService.CreateCommand valid() {
        return command("LIVING", "5.2", "3.8", "2.7", "чёрный пол");
    }

    private static ErrorCode codeOf(Runnable action) {
        return assertThrows(BusinessException.class, action::run).getErrorCode();
    }

    // ── success ──────────────────────────────────────────────────────────────────────

    @Test
    void create_withPhoto_storesTheNormalizedSource_thenPublishesTheEvent() {
        stubValidStyle();
        stubEnqueue();
        when(normalizer.normalize(any(), eq("image/jpeg")))
                .thenReturn(new DesignImageNormalizer.Normalized(normalized, 800, 600));

        DesignGenerationDto dto = service.create(userId, valid());

        ArgumentCaptor<DesignGenerationLifecycle.EnqueueCommand> enqueue =
                ArgumentCaptor.forClass(DesignGenerationLifecycle.EnqueueCommand.class);
        verify(lifecycle).enqueue(enqueue.capture());
        DesignGenerationLifecycle.EnqueueCommand c = enqueue.getValue();
        assertEquals(userId, c.userId());
        assertEquals(DesignRoomType.LIVING, c.roomType());
        assertEquals(new BigDecimal("5.20"), c.lengthM());
        assertEquals("чёрный пол", c.prompt());
        String expectedKey = "design/" + userId + "/" + c.id() + "/source.jpg";
        assertEquals(expectedKey, c.sourceKey());

        // the order matters: the object first, then the event
        var order = inOrder(storageService, kafkaTemplate);
        order.verify(storageService).putBytes(MEDIA, expectedKey, normalized, "image/jpeg");
        order.verify(kafkaTemplate).send(KafkaConfig.DESIGN_GENERATION_TOPIC, c.id().toString(), c.id().toString());

        assertEquals(DesignGenerationStatus.QUEUED, dto.status());
        assertEquals("Скандинавский", dto.style().name());
        assertEquals("https://signed", dto.sourceUrl());
        assertNull(dto.resultUrl());
        assertTrue(dto.materials().isEmpty());
    }

    @Test
    void create_countsTheRequestInTheRateLimiter() {
        stubValidStyle();
        stubEnqueue();
        when(normalizer.normalize(any(), any())).thenReturn(new DesignImageNormalizer.Normalized(normalized, 1, 1));

        service.create(userId, valid());

        verify(rateLimiter)
                .checkAndIncrement(eq("rate_limit:design:" + userId), eq(10), eq(Duration.ofHours(1)), anyString());
    }

    @Test
    void create_rateLimitExceeded_stopsBeforeTheWork() {
        stubValidStyle();
        doThrow(new BusinessException(ErrorCode.GENERAL_RATE_LIMIT))
                .when(rateLimiter)
                .checkAndIncrement(anyString(), anyInt(), any(), anyString());

        assertEquals(ErrorCode.GENERAL_RATE_LIMIT, codeOf(() -> service.create(userId, valid())));

        verifyNoInteractions(normalizer, lifecycle);
    }

    @Test
    void create_fromOwnGeneration_copiesTheSourceObject_withoutNormalizing() {
        stubValidStyle();
        stubEnqueue();
        UUID sourceId = UUID.randomUUID();
        DesignGeneration source = DesignGeneration.builder()
                .id(sourceId)
                .userId(userId)
                .sourceKey("design/old/source.jpg")
                .build();
        when(generationRepository.findByIdAndUserId(sourceId, userId)).thenReturn(Optional.of(source));
        when(storageService.downloadBytes(MEDIA, "design/old/source.jpg")).thenReturn(normalized);

        DesignGenerationService.CreateCommand command = new DesignGenerationService.CreateCommand(
                null,
                sourceId,
                "BEDROOM",
                "SCANDI",
                new BigDecimal("4"),
                new BigDecimal("3"),
                new BigDecimal("2.5"),
                null);
        service.create(userId, command);

        ArgumentCaptor<DesignGenerationLifecycle.EnqueueCommand> enqueue =
                ArgumentCaptor.forClass(DesignGenerationLifecycle.EnqueueCommand.class);
        verify(lifecycle).enqueue(enqueue.capture());
        assertEquals(sourceId, enqueue.getValue().sourceGenerationId());
        assertNotEquals("design/old/source.jpg", enqueue.getValue().sourceKey(), "every generation owns its copy");
        verify(storageService)
                .putBytes(eq(MEDIA), eq(enqueue.getValue().sourceKey()), eq(normalized), eq("image/jpeg"));
        verifyNoInteractions(normalizer);
    }

    @Test
    void create_foreignOrMissingSourceGeneration_is404() {
        stubValidStyle();
        UUID sourceId = UUID.randomUUID();
        when(generationRepository.findByIdAndUserId(sourceId, userId)).thenReturn(Optional.empty());
        DesignGenerationService.CreateCommand command = new DesignGenerationService.CreateCommand(
                null,
                sourceId,
                "LIVING",
                "SCANDI",
                new BigDecimal("4"),
                new BigDecimal("3"),
                new BigDecimal("2.5"),
                null);

        ResourceNotFoundException ex =
                assertThrows(ResourceNotFoundException.class, () -> service.create(userId, command));

        assertEquals(ErrorCode.DESIGN_NOT_FOUND, ex.getErrorCode());
        assertEquals("DESIGN_404", ex.getErrorCode().getCode());
        verifyNoInteractions(lifecycle);
    }

    @Test
    void create_storageFailure_failsTheGenerationWithRefund_andThrows() {
        stubValidStyle();
        stubEnqueue();
        when(normalizer.normalize(any(), any())).thenReturn(new DesignImageNormalizer.Normalized(normalized, 1, 1));
        doThrow(new IllegalStateException("minio down")).when(storageService).putBytes(any(), any(), any(), any());

        assertThrows(IllegalStateException.class, () -> service.create(userId, valid()));

        verify(lifecycle).fail(any(UUID.class), eq(DesignFailureCode.INTERNAL));
        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    void create_synchronousKafkaFailure_failsTheGenerationWithRefund() {
        stubValidStyle();
        stubEnqueue();
        when(normalizer.normalize(any(), any())).thenReturn(new DesignImageNormalizer.Normalized(normalized, 1, 1));
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenThrow(new IllegalStateException("kafka"));

        DesignGenerationDto dto = service.create(userId, valid());

        assertEquals(DesignGenerationStatus.QUEUED, dto.status());
        verify(lifecycle).fail(any(UUID.class), eq(DesignFailureCode.INTERNAL));
    }

    @Test
    void create_asyncKafkaFailure_failsTheGenerationWithRefund_andNotifies() {
        stubValidStyle();
        stubEnqueue();
        when(normalizer.normalize(any(), any())).thenReturn(new DesignImageNormalizer.Normalized(normalized, 1, 1));
        java.util.concurrent.CompletableFuture<org.springframework.kafka.support.SendResult<String, String>> failed =
                new java.util.concurrent.CompletableFuture<>();
        failed.completeExceptionally(new IllegalStateException("broker down"));
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenReturn(failed);
        DesignGeneration failedGeneration =
                DesignGeneration.builder().id(UUID.randomUUID()).build();
        when(lifecycle.fail(any(UUID.class), eq(DesignFailureCode.INTERNAL))).thenReturn(Optional.of(failedGeneration));

        service.create(userId, valid());

        verify(lifecycle).fail(any(UUID.class), eq(DesignFailureCode.INTERNAL));
        verify(notifier).notifyFailed(failedGeneration);
    }

    @Test
    void create_deliveredEvent_doesNotFailAnything() {
        stubValidStyle();
        stubEnqueue();
        when(normalizer.normalize(any(), any())).thenReturn(new DesignImageNormalizer.Normalized(normalized, 1, 1));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(java.util.concurrent.CompletableFuture.completedFuture(null));

        service.create(userId, valid());

        verify(lifecycle, never()).fail(any(), any());
    }

    @Test
    void invalidInput_carriesTheFieldInDetails() {
        stubValidStyle();
        BusinessException size = assertThrows(
                BusinessException.class, () -> service.create(userId, command("LIVING", "0.5", "4", "2.7", null)));
        assertEquals("dimensions", size.getDetails().get("field"));
        BusinessException prompt = assertThrows(
                BusinessException.class,
                () -> service.create(userId, command("LIVING", "5", "4", "2.7", "a".repeat(501))));
        assertEquals("prompt", prompt.getDetails().get("field"));
        MockMultipartFile huge =
                new MockMultipartFile("photo", "big.jpg", "image/jpeg", new byte[15 * 1024 * 1024 + 1]);
        BusinessException photo = assertThrows(
                BusinessException.class,
                () -> service.create(
                        userId,
                        new DesignGenerationService.CreateCommand(
                                huge,
                                null,
                                "LIVING",
                                "SCANDI",
                                new BigDecimal("5"),
                                new BigDecimal("4"),
                                new BigDecimal("2.7"),
                                null)));
        assertEquals("photo", photo.getDetails().get("field"));
        assertEquals("size", photo.getDetails().get("reason"));
    }

    // ── validation (TZ p. 4.3) ───────────────────────────────────────────────────────

    @Test
    void roomType_unknown_isDesign004() {
        assertEquals(
                ErrorCode.DESIGN_STYLE_NOT_FOUND,
                codeOf(() -> service.create(userId, command("GARAGE", "5", "4", "2.7", null))));
        assertEquals(
                ErrorCode.DESIGN_STYLE_NOT_FOUND,
                codeOf(() -> service.create(userId, command(null, "5", "4", "2.7", null))));
    }

    @Test
    void style_unknown_isDesign004() {
        when(styleService.requireActiveStyle("SCANDI"))
                .thenThrow(new BusinessException(ErrorCode.DESIGN_STYLE_NOT_FOUND));

        assertEquals(ErrorCode.DESIGN_STYLE_NOT_FOUND, codeOf(() -> service.create(userId, valid())));
    }

    @Test
    void sizes_atTheBoundariesAreAccepted() {
        stubValidStyle();
        stubEnqueue();
        when(normalizer.normalize(any(), any())).thenReturn(new DesignImageNormalizer.Normalized(normalized, 1, 1));

        assertDoesNotThrow(() -> service.create(userId, command("LIVING", "1.0", "1.00", "2.0", null)));
        assertDoesNotThrow(() -> service.create(userId, command("LIVING", "30.0", "30", "6.0", null)));
        assertDoesNotThrow(() -> service.create(userId, command("LIVING", "5.25", "3.01", "2.55", null)));
    }

    @Test
    void sizes_outsideTheBoundariesOrWithTooFineStep_areDesign003() {
        stubValidStyle();

        for (String[] sizes : new String[][] {
            {"0.99", "4", "2.7"},
            {"30.01", "4", "2.7"},
            {"5", "0.99", "2.7"},
            {"5", "30.01", "2.7"},
            {"5", "4", "1.99"},
            {"5", "4", "6.01"},
            {"5.123", "4", "2.7"},
            {"5", "4", "2.705"}
        }) {
            assertEquals(
                    ErrorCode.DESIGN_INVALID_INPUT,
                    codeOf(() -> service.create(userId, command("LIVING", sizes[0], sizes[1], sizes[2], null))),
                    String.join("x", sizes));
        }
        verifyNoInteractions(lifecycle);
    }

    @Test
    void prompt_500CharactersIsAccepted_501IsNot_andItIsTrimmed() {
        stubValidStyle();
        stubEnqueue();
        when(normalizer.normalize(any(), any())).thenReturn(new DesignImageNormalizer.Normalized(normalized, 1, 1));

        service.create(userId, command("LIVING", "5", "4", "2.7", "  " + "a".repeat(500) + "  "));
        ArgumentCaptor<DesignGenerationLifecycle.EnqueueCommand> enqueue =
                ArgumentCaptor.forClass(DesignGenerationLifecycle.EnqueueCommand.class);
        verify(lifecycle).enqueue(enqueue.capture());
        assertEquals(500, enqueue.getValue().prompt().length());

        assertEquals(
                ErrorCode.DESIGN_INVALID_INPUT,
                codeOf(() -> service.create(userId, command("LIVING", "5", "4", "2.7", "a".repeat(501)))));
    }

    @Test
    void blankPrompt_isStoredAsNull() {
        stubValidStyle();
        stubEnqueue();
        when(normalizer.normalize(any(), any())).thenReturn(new DesignImageNormalizer.Normalized(normalized, 1, 1));

        service.create(userId, command("LIVING", "5", "4", "2.7", "   "));

        ArgumentCaptor<DesignGenerationLifecycle.EnqueueCommand> enqueue =
                ArgumentCaptor.forClass(DesignGenerationLifecycle.EnqueueCommand.class);
        verify(lifecycle).enqueue(enqueue.capture());
        assertNull(enqueue.getValue().prompt());
    }

    @Test
    void photoAndSourceGenerationTogether_orNeither_isDesign003() {
        stubValidStyle();
        DesignGenerationService.CreateCommand both = new DesignGenerationService.CreateCommand(
                photo,
                UUID.randomUUID(),
                "LIVING",
                "SCANDI",
                new BigDecimal("5"),
                new BigDecimal("4"),
                new BigDecimal("2.7"),
                null);
        DesignGenerationService.CreateCommand neither = new DesignGenerationService.CreateCommand(
                null, null, "LIVING", "SCANDI", new BigDecimal("5"), new BigDecimal("4"), new BigDecimal("2.7"), null);
        DesignGenerationService.CreateCommand emptyFile = new DesignGenerationService.CreateCommand(
                new MockMultipartFile("photo", "x.jpg", "image/jpeg", new byte[0]),
                null,
                "LIVING",
                "SCANDI",
                new BigDecimal("5"),
                new BigDecimal("4"),
                new BigDecimal("2.7"),
                null);

        assertEquals(ErrorCode.DESIGN_INVALID_INPUT, codeOf(() -> service.create(userId, both)));
        assertEquals(ErrorCode.DESIGN_INVALID_INPUT, codeOf(() -> service.create(userId, neither)));
        assertEquals(ErrorCode.DESIGN_INVALID_INPUT, codeOf(() -> service.create(userId, emptyFile)));
    }

    @Test
    void photoOf15MBPlusOneByte_isDesign003_withoutDecoding() {
        stubValidStyle();
        MockMultipartFile huge =
                new MockMultipartFile("photo", "big.jpg", "image/jpeg", new byte[15 * 1024 * 1024 + 1]);
        DesignGenerationService.CreateCommand command = new DesignGenerationService.CreateCommand(
                huge, null, "LIVING", "SCANDI", new BigDecimal("5"), new BigDecimal("4"), new BigDecimal("2.7"), null);

        assertEquals(ErrorCode.DESIGN_INVALID_INPUT, codeOf(() -> service.create(userId, command)));

        verifyNoInteractions(normalizer, lifecycle);
    }

    @Test
    void badPhoto_fromTheNormalizer_isPropagated_andNothingIsCharged() {
        stubValidStyle();
        when(normalizer.normalize(any(), any())).thenThrow(new BusinessException(ErrorCode.DESIGN_INVALID_INPUT));

        assertEquals(ErrorCode.DESIGN_INVALID_INPUT, codeOf(() -> service.create(userId, valid())));

        verifyNoInteractions(lifecycle);
    }

    // ── get / list / delete ──────────────────────────────────────────────────────────

    private DesignGeneration stored(DesignGenerationStatus status) {
        return DesignGeneration.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .status(status)
                .plan(DesignPlan.PRO)
                .quotaPeriodKey("PRO:x")
                .styleCode("SCANDI")
                .roomType(DesignRoomType.LIVING)
                .roomLengthM(new BigDecimal("5.20"))
                .roomWidthM(new BigDecimal("3.80"))
                .roomHeightM(new BigDecimal("2.70"))
                .sourceKey("design/u/g/source.jpg")
                .resultKey(status == DesignGenerationStatus.DONE ? "design/u/g/result.jpg" : null)
                .createdAt(OffsetDateTime.parse("2026-11-28T05:00:00Z"))
                .build();
    }

    @Test
    void get_foreignGeneration_is404_notForbidden() {
        UUID id = UUID.randomUUID();
        when(generationRepository.findByIdAndUserId(id, userId)).thenReturn(Optional.empty());

        ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class, () -> service.get(userId, id));

        assertEquals("DESIGN_404", ex.getErrorCode().getCode());
    }

    @Test
    void get_done_returnsMaterialsWithNamesAndUnits_andBothLinks() {
        DesignGeneration g = stored(DesignGenerationStatus.DONE);
        when(generationRepository.findByIdAndUserId(g.getId(), userId)).thenReturn(Optional.of(g));
        when(materialRepository.findByGenerationId(g.getId()))
                .thenReturn(List.of(
                        DesignGenerationMaterial.builder()
                                .generationId(g.getId())
                                .category(DesignMaterialCategory.WALLS)
                                .materialCode("WALLS_A")
                                .source(DesignMaterialSource.STYLE)
                                .build(),
                        DesignGenerationMaterial.builder()
                                .generationId(g.getId())
                                .category(DesignMaterialCategory.FLOOR)
                                .materialCode("FLOOR_A")
                                .source(DesignMaterialSource.PROMPT)
                                .build()));
        when(styleService.materialsByCode())
                .thenReturn(Map.of(
                        "FLOOR_A",
                                DesignMaterial.builder()
                                        .code("FLOOR_A")
                                        .category(DesignMaterialCategory.FLOOR)
                                        .nameRu("Пол А")
                                        .promptEn("p")
                                        .unit("M2")
                                        .build(),
                        "WALLS_A",
                                DesignMaterial.builder()
                                        .code("WALLS_A")
                                        .category(DesignMaterialCategory.WALLS)
                                        .nameRu("Стены А")
                                        .promptEn("p")
                                        .unit("M2")
                                        .build()));
        when(styleService.styleNames()).thenReturn(Map.of("SCANDI", "Скандинавский"));
        when(storageService.getPresignedUrl(eq(MEDIA), anyString()))
                .thenAnswer(i -> "https://signed/" + i.getArgument(1));

        DesignGenerationDto dto = service.get(userId, g.getId());

        assertEquals(2, dto.materials().size());
        assertEquals(DesignMaterialCategory.FLOOR, dto.materials().get(0).category(), "ordered by category");
        assertEquals("Пол", dto.materials().get(0).categoryName());
        assertEquals("Пол А", dto.materials().get(0).name());
        assertEquals("M2", dto.materials().get(0).unit());
        assertEquals(DesignMaterialSource.PROMPT, dto.materials().get(0).source());
        assertEquals("https://signed/design/u/g/result.jpg", dto.resultUrl());
        assertEquals("https://signed/design/u/g/source.jpg", dto.sourceUrl());
        assertEquals(new BigDecimal("5.20"), dto.room().lengthM());
    }

    @Test
    void get_notDone_hasNoMaterialsAndNoResultLink() {
        DesignGeneration g = stored(DesignGenerationStatus.PROCESSING);
        when(generationRepository.findByIdAndUserId(g.getId(), userId)).thenReturn(Optional.of(g));
        when(styleService.styleNames()).thenReturn(Map.of("SCANDI", "Скандинавский"));
        when(storageService.getPresignedUrl(eq(MEDIA), anyString())).thenReturn("https://signed");

        DesignGenerationDto dto = service.get(userId, g.getId());

        assertTrue(dto.materials().isEmpty());
        assertNull(dto.resultUrl());
        verifyNoInteractions(materialRepository);
    }

    @Test
    void delete_inProgress_isDesign006_andNothingIsDeleted() {
        for (DesignGenerationStatus status :
                List.of(DesignGenerationStatus.QUEUED, DesignGenerationStatus.PROCESSING)) {
            DesignGeneration g = stored(status);
            when(generationRepository.findByIdAndUserId(g.getId(), userId)).thenReturn(Optional.of(g));

            assertEquals(ErrorCode.DESIGN_NOT_DELETABLE, codeOf(() -> service.delete(userId, g.getId())));
        }
        verify(generationRepository, never()).delete(any());
    }

    @Test
    void delete_finished_removesTheRecordAndTheObjects_andNeverTouchesTheQuota() {
        DesignGeneration g = stored(DesignGenerationStatus.DONE);
        when(generationRepository.findByIdAndUserId(g.getId(), userId)).thenReturn(Optional.of(g));

        service.delete(userId, g.getId());

        verify(generationRepository).delete(g);
        verify(storageService).delete(MEDIA, "design/u/g/source.jpg");
        verify(storageService).delete(MEDIA, "design/u/g/result.jpg");
        verifyNoInteractions(lifecycle); // the lifecycle owns every quota refund: deleting returns nothing
    }

    @Test
    void delete_failedWithoutResult_removesOnlyTheSource() {
        DesignGeneration g = stored(DesignGenerationStatus.FAILED);
        when(generationRepository.findByIdAndUserId(g.getId(), userId)).thenReturn(Optional.of(g));

        service.delete(userId, g.getId());

        verify(storageService).delete(MEDIA, "design/u/g/source.jpg");
        verify(storageService, times(1)).delete(eq(MEDIA), anyString());
    }

    @Test
    void delete_storageError_doesNotFailTheDeletion() {
        DesignGeneration g = stored(DesignGenerationStatus.DONE);
        when(generationRepository.findByIdAndUserId(g.getId(), userId)).thenReturn(Optional.of(g));
        doThrow(new IllegalStateException("minio")).when(storageService).delete(any(), any());

        assertDoesNotThrow(() -> service.delete(userId, g.getId()));
    }

    @Test
    void delete_foreignGeneration_is404() {
        UUID id = UUID.randomUUID();
        when(generationRepository.findByIdAndUserId(id, userId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.delete(userId, id));
    }
}
