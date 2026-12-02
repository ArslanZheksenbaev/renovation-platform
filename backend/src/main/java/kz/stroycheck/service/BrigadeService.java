package kz.stroycheck.service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.AdminPendingBrigadeDto;
import kz.stroycheck.dto.BrigadeDto;
import kz.stroycheck.dto.BrigadeListDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.UpdateBrigadeRequest;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.ReviewRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Service for brigade profile management: catalog, profile updates,
 * verification.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BrigadeService {

    private final BrigadeRepository brigadeRepository;
    private final ReviewRepository reviewRepository;
    private final StorageService storageService;
    private final MinioConfig minioConfig;

    /**
     * List brigades with optional city filter (only verified by default).
     */
    @Cacheable(value = "brigades", key = "'list-' + (#city ?: 'all') + '-' + #page + '-' + #size")
    @Transactional(readOnly = true)
    public PageResponse<BrigadeListDto> listBrigades(String city, int page, int size) {
        PageRequest pageRequest =
                kz.stroycheck.util.PageUtils.createPageRequest(page, size, Sort.by(Sort.Direction.DESC, "rating"));

        Page<BrigadeProfile> profiles = (city != null && !city.isBlank())
                ? brigadeRepository.findVerifiedByCity(city, pageRequest)
                : brigadeRepository.findAllVerified(pageRequest);

        List<BrigadeListDto> items =
                profiles.getContent().stream().map(this::toListDto).toList();

        return PageResponse.of(items, profiles.getTotalElements(), page, size);
    }

    /**
     * Get a brigade profile by its profile ID.
     */
    @Cacheable(value = "brigade", key = "#brigadeProfileId")
    @Transactional(readOnly = true)
    public BrigadeDto getBrigadeById(UUID brigadeProfileId) {
        BrigadeProfile profile = brigadeRepository
                .findById(brigadeProfileId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BRIGADE_NOT_FOUND));
        return toDto(profile);
    }

    /**
     * Get a brigade profile by user ID.
     */
    @Cacheable(value = "brigadeByUserId", key = "#userId")
    @Transactional(readOnly = true)
    public BrigadeDto getBrigadeByUserId(UUID userId) {
        BrigadeProfile profile = brigadeRepository
                .findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BRIGADE_NOT_FOUND));
        return toDto(profile);
    }

    /**
     * Update the brigade's own profile.
     */
    @CacheEvict(
            value = {"brigades", "brigade", "brigadeByUserId"},
            allEntries = true)
    @Transactional
    public BrigadeDto updateMyProfile(UUID userId, UpdateBrigadeRequest request) {
        BrigadeProfile profile = brigadeRepository
                .findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BRIGADE_NOT_FOUND));

        if (request.description() != null) {
            profile.setDescription(request.description());
        }
        if (request.experienceYears() != null) {
            profile.setExperienceYears(request.experienceYears());
        }
        if (request.specializations() != null) {
            profile.setSpecializations(request.specializations());
        }
        if (request.portfolioUrls() != null) {
            profile.setPortfolioUrls(request.portfolioUrls());
        }

        profile = brigadeRepository.save(profile);
        log.info("Brigade profile updated: userId={}", userId);
        return toDto(profile);
    }

    /**
     * Upload verification documents for the brigade.
     */
    @CacheEvict(
            value = {"brigades", "brigade", "brigadeByUserId"},
            allEntries = true)
    @Transactional
    public BrigadeDto uploadVerificationDocs(UUID userId, List<MultipartFile> files) {
        BrigadeProfile profile = brigadeRepository
                .findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BRIGADE_NOT_FOUND));

        List<String> urls = new ArrayList<>();
        if (profile.getVerificationDocUrls() != null) {
            urls.addAll(profile.getVerificationDocUrls());
        }

        for (MultipartFile file : files) {
            String key = storageService.upload(minioConfig.getBuckets().getDocuments(), file, "verification");
            urls.add(key);
        }

        profile.setVerificationDocUrls(urls);
        profile = brigadeRepository.save(profile);
        log.info("Verification docs uploaded: userId={}, count={}", userId, files.size());
        return toDto(profile);
    }

    /**
     * Verify a brigade (ADMIN only).
     */
    @CacheEvict(
            value = {"brigades", "brigade", "brigadeByUserId"},
            allEntries = true)
    @Transactional
    public BrigadeDto verifyBrigade(UUID brigadeProfileId, UUID adminUserId) {
        BrigadeProfile profile = brigadeRepository
                .findById(brigadeProfileId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BRIGADE_NOT_FOUND));

        profile.setIsVerified(true);
        profile.setVerifiedAt(OffsetDateTime.now());
        profile.setVerifiedBy(adminUserId);

        profile = brigadeRepository.save(profile);
        log.info("Brigade verified: profileId={}, by admin={}", brigadeProfileId, adminUserId);
        return toDto(profile);
    }

    /**
     * List pending (unverified) brigades for admin review.
     */
    @Transactional(readOnly = true)
    public PageResponse<AdminPendingBrigadeDto> listPendingBrigades(int page, int size) {
        PageRequest pageRequest =
                kz.stroycheck.util.PageUtils.createPageRequest(page, size, Sort.by(Sort.Direction.ASC, "createdAt"));
        Page<BrigadeProfile> profiles = brigadeRepository.findAllPendingVerification(pageRequest);

        List<AdminPendingBrigadeDto> items =
                profiles.getContent().stream().map(this::toPendingDto).toList();

        return PageResponse.of(items, profiles.getTotalElements(), page, size);
    }

    // ── Mappers ──────────────────────────────────────────────────

    /** Admin review view: verification docs live in the private documents bucket, so hand out presigned links. */
    private AdminPendingBrigadeDto toPendingDto(BrigadeProfile p) {
        User u = p.getUser();
        List<String> docUrls = p.getVerificationDocUrls() == null
                ? java.util.Collections.emptyList()
                : p.getVerificationDocUrls().stream()
                        .filter(java.util.Objects::nonNull)
                        .map(key -> key.startsWith("http")
                                ? key
                                : storageService.getPresignedUrl(
                                        minioConfig.getBuckets().getDocuments(), key))
                        .toList();
        return new AdminPendingBrigadeDto(
                p.getId(),
                u.getId(),
                u.getFullName(),
                u.getEmail(),
                u.getPhone(),
                u.getCity(),
                u.getAvatarUrl(),
                p.getDescription(),
                p.getExperienceYears(),
                p.getSpecializations(),
                docUrls,
                p.getIsVerified(),
                p.getCreatedAt());
    }

    private BrigadeDto toDto(BrigadeProfile p) {
        User u = p.getUser();
        List<String> freshPortfolioUrls = p.getPortfolioUrls() != null
                ? p.getPortfolioUrls().stream()
                        .map(key -> (key == null || key.startsWith("http"))
                                ? key
                                : storageService.getPresignedUrl(
                                        minioConfig.getBuckets().getMedia(), key))
                        .toList()
                : java.util.Collections.emptyList();

        return new BrigadeDto(
                p.getId(),
                u.getId(),
                u.getFullName(),
                u.getEmail(),
                u.getPhone(),
                u.getCity(),
                u.getAvatarUrl(),
                p.getDescription(),
                p.getExperienceYears(),
                p.getSpecializations(),
                freshPortfolioUrls,
                p.getIsVerified(),
                p.getVerifiedAt(),
                p.getRating(),
                p.getTotalOrders(),
                p.getTotalEarned(),
                p.getCreatedAt(),
                p.getVerificationDocUrls() == null
                        ? 0
                        : p.getVerificationDocUrls().size());
    }

    private BrigadeListDto toListDto(BrigadeProfile p) {
        User u = p.getUser();
        return new BrigadeListDto(
                p.getId(),
                u.getId(),
                u.getFullName(),
                u.getCity(),
                u.getAvatarUrl(),
                p.getSpecializations(),
                p.getIsVerified(),
                p.getRating(),
                p.getTotalOrders(),
                p.getExperienceYears());
    }
}
