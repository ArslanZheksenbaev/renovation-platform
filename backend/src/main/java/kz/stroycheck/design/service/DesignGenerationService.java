package kz.stroycheck.design.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.config.KafkaConfig;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.dto.DesignGenerationDto;
import kz.stroycheck.design.dto.DesignGenerationListItemDto;
import kz.stroycheck.design.dto.DesignGenerationMaterialDto;
import kz.stroycheck.design.entity.DesignFailureCode;
import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.design.entity.DesignGenerationMaterial;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignMaterial;
import kz.stroycheck.design.entity.DesignRoomType;
import kz.stroycheck.design.entity.DesignStyle;
import kz.stroycheck.design.repository.DesignGenerationMaterialRepository;
import kz.stroycheck.design.repository.DesignGenerationRepository;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.security.AuthRateLimiter;
import kz.stroycheck.service.StorageService;
import kz.stroycheck.util.AfterCommit;
import kz.stroycheck.util.PageUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Create, read, list and delete of generations (TZ-9, p. 4.3, 4.7 and 5).
 * The pipeline (LLM, provider) runs later in {@code DesignGenerationConsumer}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DesignGenerationService {

    static final BigDecimal MIN_LENGTH_WIDTH = new BigDecimal("1.0");
    static final BigDecimal MAX_LENGTH_WIDTH = new BigDecimal("30.0");
    static final BigDecimal MIN_HEIGHT = new BigDecimal("2.0");
    static final BigDecimal MAX_HEIGHT = new BigDecimal("6.0");

    private final DesignProperties properties;
    private final DesignGenerationRepository generationRepository;
    private final DesignGenerationMaterialRepository generationMaterialRepository;
    private final DesignGenerationLifecycle lifecycle;
    private final DesignStyleService styleService;
    private final DesignImageNormalizer normalizer;
    private final StorageService storageService;
    private final MinioConfig minioConfig;
    private final AuthRateLimiter rateLimiter;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final DesignNotifier notifier;

    /** The parameters of the create request: a photo or an own earlier generation as the source. */
    public record CreateCommand(
            MultipartFile photo,
            UUID sourceGenerationId,
            String roomType,
            String styleCode,
            BigDecimal lengthM,
            BigDecimal widthM,
            BigDecimal heightM,
            String prompt) {}

    /**
     * Creates a QUEUED generation. The source photo is stored and the event is published after the commit; when
     * the storing fails the generation becomes FAILED with a refund and the call fails with 500.
     */
    public DesignGenerationDto create(UUID userId, CreateCommand command) {
        DesignRoomType roomType = parseRoomType(command.roomType());
        DesignStyle style = styleService.requireActiveStyle(command.styleCode());
        BigDecimal length = checkSize(command.lengthM(), MIN_LENGTH_WIDTH, MAX_LENGTH_WIDTH, "length");
        BigDecimal width = checkSize(command.widthM(), MIN_LENGTH_WIDTH, MAX_LENGTH_WIDTH, "width");
        BigDecimal height = checkSize(command.heightM(), MIN_HEIGHT, MAX_HEIGHT, "height");
        String prompt = checkPrompt(command.prompt());
        boolean hasPhoto = command.photo() != null && !command.photo().isEmpty();
        if (hasPhoto == (command.sourceGenerationId() != null)) {
            throw DesignInvalidInput.photo("unreadable", "Send either a photo or sourceGenerationId");
        }

        DesignProperties.RateLimit limit = properties.getRateLimit();
        rateLimiter.checkAndIncrement(
                "rate_limit:design:" + userId,
                limit.getMax(),
                limit.getWindow(),
                "Слишком много запросов на генерацию. Попробуйте позже");

        byte[] photoBytes = null;
        DesignGeneration sourceGeneration = null;
        if (hasPhoto) {
            photoBytes = readPhoto(command.photo());
        } else {
            sourceGeneration = generationRepository
                    .findByIdAndUserId(command.sourceGenerationId(), userId)
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DESIGN_NOT_FOUND));
            if (sourceGeneration.getSourceKey() == null) {
                throw new ResourceNotFoundException(ErrorCode.DESIGN_NOT_FOUND);
            }
        }

        UUID id = UUID.randomUUID();
        String sourceKey = "design/" + userId + "/" + id + "/source.jpg";
        DesignGeneration generation = lifecycle.enqueue(new DesignGenerationLifecycle.EnqueueCommand(
                id,
                userId,
                roomType,
                style.getCode(),
                prompt,
                length,
                width,
                height,
                sourceKey,
                sourceGeneration == null ? null : sourceGeneration.getId()));

        // after the commit of enqueue(): the source object and the event
        try {
            byte[] jpeg = photoBytes != null
                    ? photoBytes
                    : storageService.downloadBytes(media(), sourceGeneration.getSourceKey());
            storageService.putBytes(media(), sourceKey, jpeg, "image/jpeg");
        } catch (RuntimeException e) {
            log.error("Cannot store the source photo of the design {}", id, e);
            lifecycle.fail(id, DesignFailureCode.INTERNAL);
            throw new IllegalStateException("Cannot store the source photo", e);
        }
        publish(id);
        return toDto(generation, List.of());
    }

    @Transactional(readOnly = true)
    public DesignGenerationDto get(UUID userId, UUID id) {
        DesignGeneration generation = generationRepository
                .findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DESIGN_NOT_FOUND));
        List<DesignGenerationMaterial> materials = generation.getStatus() == DesignGenerationStatus.DONE
                ? generationMaterialRepository.findByGenerationId(id)
                : List.of();
        return toDto(generation, materials);
    }

    @Transactional(readOnly = true)
    public PageResponse<DesignGenerationListItemDto> list(UUID userId, int page, int size) {
        Page<DesignGeneration> result =
                generationRepository.findByUserIdOrderByCreatedAtDesc(userId, PageUtils.createPageRequest(page, size));
        Map<String, String> styleNames = styleService.styleNames();
        List<DesignGenerationListItemDto> items = result.getContent().stream()
                .map(g -> new DesignGenerationListItemDto(
                        g.getId(),
                        g.getStatus(),
                        styleNames.getOrDefault(g.getStyleCode(), g.getStyleCode()),
                        g.getRoomType(),
                        presign(
                                g.getStatus() == DesignGenerationStatus.DONE && g.getResultKey() != null
                                        ? g.getResultKey()
                                        : g.getSourceKey()),
                        g.getCreatedAt()))
                .toList();
        return PageResponse.of(items, result.getTotalElements(), result.getNumber(), result.getSize());
    }

    /**
     * Deletes the record and, best effort after the commit, its source and result. The quota is not returned.
     */
    @Transactional
    public void delete(UUID userId, UUID id) {
        DesignGeneration generation = generationRepository
                .findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DESIGN_NOT_FOUND));
        if (generation.getStatus() == DesignGenerationStatus.QUEUED
                || generation.getStatus() == DesignGenerationStatus.PROCESSING) {
            throw new BusinessException(ErrorCode.DESIGN_NOT_DELETABLE);
        }
        generationRepository.delete(generation);
        String sourceKey = generation.getSourceKey();
        String resultKey = generation.getResultKey();
        AfterCommit.run(() -> {
            removeQuietly(sourceKey);
            removeQuietly(resultKey);
        });
    }

    // ── helpers ──────────────────────────────────────────────────────────────────────────

    private void publish(UUID id) {
        try {
            var sending = kafkaTemplate.send(KafkaConfig.DESIGN_GENERATION_TOPIC, id.toString(), id.toString());
            if (sending != null) {
                // the send is asynchronous: a lost event must not hold the slot for the 15 minutes of the watchdog
                sending.whenComplete((result, error) -> {
                    if (error != null) {
                        log.error("The design generation event {} was not delivered", id, error);
                        failUndelivered(id);
                    }
                });
            }
        } catch (RuntimeException e) {
            log.error("Cannot publish the design generation event {}", id, e);
            failUndelivered(id);
        }
    }

    /** The worker will never see the generation: FAILED with the quota refund. */
    private void failUndelivered(UUID id) {
        try {
            lifecycle.fail(id, DesignFailureCode.INTERNAL).ifPresent(notifier::notifyFailed);
        } catch (RuntimeException e) {
            log.error("Cannot fail the undelivered design generation {}, left to the watchdog", id, e);
        }
    }

    private void removeQuietly(String key) {
        if (key == null) {
            return;
        }
        try {
            storageService.delete(media(), key);
        } catch (RuntimeException e) {
            log.warn("Cannot delete the design object {}", key, e);
        }
    }

    private byte[] readPhoto(MultipartFile photo) {
        if (photo.getSize() > properties.getPhoto().getMaxBytes()) {
            throw DesignInvalidInput.photo(
                    "size", "The photo is larger than " + properties.getPhoto().getMaxBytes() / (1024 * 1024) + " MB");
        }
        try {
            return normalizer
                    .normalize(photo.getBytes(), photo.getContentType())
                    .bytes();
        } catch (IOException e) {
            throw DesignInvalidInput.photo("unreadable", "The photo cannot be read");
        }
    }

    private DesignRoomType parseRoomType(String value) {
        try {
            return DesignRoomType.valueOf(value == null ? "" : value.trim());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.DESIGN_STYLE_NOT_FOUND, "Unknown room type");
        }
    }

    private BigDecimal checkSize(BigDecimal value, BigDecimal min, BigDecimal max, String name) {
        if (value == null
                || value.compareTo(min) < 0
                || value.compareTo(max) > 0
                || value.stripTrailingZeros().scale() > 2) {
            throw DesignInvalidInput.dimensions(
                    "The " + name + " of the room must be from " + min + " to " + max + " m, step 0.01");
        }
        return value.setScale(2, java.math.RoundingMode.UNNECESSARY);
    }

    private String checkPrompt(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            return null;
        }
        String trimmed = prompt.trim();
        if (trimmed.length() > properties.getPromptMaxLength()) {
            throw DesignInvalidInput.prompt(
                    "The wishes are longer than " + properties.getPromptMaxLength() + " characters");
        }
        return trimmed;
    }

    private String media() {
        return minioConfig.getBuckets().getMedia();
    }

    private String presign(String key) {
        if (key == null) {
            return null;
        }
        try {
            return storageService.getPresignedUrl(media(), key);
        } catch (RuntimeException e) {
            log.warn("Cannot sign the link of {}", key);
            return null;
        }
    }

    private DesignGenerationDto toDto(DesignGeneration g, List<DesignGenerationMaterial> materials) {
        Map<String, DesignMaterial> catalog = materials.isEmpty() ? Map.of() : styleService.materialsByCode();
        List<DesignGenerationMaterialDto> materialDtos = materials.stream()
                .sorted(Comparator.comparing(m -> m.getCategory().ordinal()))
                .map(m -> {
                    DesignMaterial material = catalog.get(m.getMaterialCode());
                    return new DesignGenerationMaterialDto(
                            m.getCategory(),
                            m.getCategory().getNameRu(),
                            m.getMaterialCode(),
                            material == null ? m.getMaterialCode() : material.getNameRu(),
                            material == null ? null : material.getUnit(),
                            m.getSource());
                })
                .toList();
        String styleName = styleService.styleNames().getOrDefault(g.getStyleCode(), g.getStyleCode());
        return new DesignGenerationDto(
                g.getId(),
                g.getStatus(),
                g.getPlan(),
                new DesignGenerationDto.StyleRef(g.getStyleCode(), styleName),
                g.getRoomType(),
                g.getUserPrompt(),
                new DesignGenerationDto.Room(g.getRoomLengthM(), g.getRoomWidthM(), g.getRoomHeightM()),
                presign(g.getSourceKey()),
                g.getStatus() == DesignGenerationStatus.DONE ? presign(g.getResultKey()) : null,
                materialDtos,
                g.getNotInCatalog() == null ? List.of() : g.getNotInCatalog(),
                g.getErrorCode(),
                g.getErrorMessage(),
                g.getCreatedAt(),
                g.getFinishedAt());
    }
}
