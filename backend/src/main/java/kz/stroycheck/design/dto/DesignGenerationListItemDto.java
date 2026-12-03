package kz.stroycheck.design.dto;

import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignRoomType;

public record DesignGenerationListItemDto(
        UUID id,
        DesignGenerationStatus status,
        String styleName,
        DesignRoomType roomType,
        String thumbnailUrl,
        OffsetDateTime createdAt) {}
