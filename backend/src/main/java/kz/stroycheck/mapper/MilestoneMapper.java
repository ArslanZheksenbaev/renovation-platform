package kz.stroycheck.mapper;

import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.CriterionDto;
import kz.stroycheck.dto.MilestoneDto;
import kz.stroycheck.dto.MilestoneMediaDto;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.MilestoneCriterion;
import kz.stroycheck.entity.MilestoneMedia;
import kz.stroycheck.service.StorageService;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * MapStruct mapper for Milestone and MilestoneMedia entities.
 */
@Mapper(componentModel = "spring")
public abstract class MilestoneMapper {

    @Autowired
    protected StorageService storageService;

    @Autowired
    protected MinioConfig minioConfig;

    @Mapping(target = "orderId", source = "order.id")
    @Mapping(target = "media", source = "media")
    @Mapping(target = "criteria", source = "criteria")
    public abstract MilestoneDto toDto(Milestone milestone);

    @Mapping(target = "milestoneId", source = "milestone.id")
    public abstract CriterionDto toCriterionDto(MilestoneCriterion criterion);

    @Mapping(target = "milestoneId", source = "milestone.id")
    @Mapping(target = "uploadedBy", source = "uploadedBy.id")
    @Mapping(target = "criterionId", source = "criterion.id")
    @Mapping(
            target = "exifWarning",
            expression =
                    "java(kz.stroycheck.util.PhotoEvidence.isSuspicious(milestoneMedia.getExifTakenAt(), milestoneMedia.getCreatedAt()))")
    @Mapping(
            target = "fileUrl",
            expression =
                    "java(storageService.getPresignedUrl(minioConfig.getBuckets().getMedia(), milestoneMedia.getFileKey()))")
    public abstract MilestoneMediaDto toMediaDto(MilestoneMedia milestoneMedia);
}
