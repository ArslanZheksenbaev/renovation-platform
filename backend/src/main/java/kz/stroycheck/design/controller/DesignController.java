package kz.stroycheck.design.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.dto.DesignGenerationDto;
import kz.stroycheck.design.dto.DesignGenerationListItemDto;
import kz.stroycheck.design.dto.DesignQuotaDto;
import kz.stroycheck.design.dto.DesignStyleDto;
import kz.stroycheck.design.service.DesignGenerationService;
import kz.stroycheck.design.service.DesignPlanService;
import kz.stroycheck.design.service.DesignStyleService;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** Design generation from a room photo (TZ-9, p. 5.1 - 5.6). */
@RestController
@RequestMapping("/api/v1/design")
@RequiredArgsConstructor
@Tag(name = "Design", description = "Interior design generation from a room photo")
@ConditionalOnProperty(prefix = DesignProperties.PREFIX, name = "enabled", havingValue = "true", matchIfMissing = true)
public class DesignController {

    private final DesignStyleService styleService;
    private final DesignPlanService planService;
    private final DesignGenerationService generationService;
    private final SecurityUtils securityUtils;

    @GetMapping("/styles")
    @Operation(summary = "Active styles with their default materials (any authenticated user, cached 1 hour)")
    public ResponseEntity<ApiResponse<List<DesignStyleDto>>> styles() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .body(ApiResponse.success(styleService.listActiveStyles()));
    }

    @GetMapping("/quota")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Plan, limit and the rest of the quota of the current user")
    public ResponseEntity<ApiResponse<DesignQuotaDto>> quota() {
        return ResponseEntity.ok(ApiResponse.success(planService.quota(securityUtils.getCurrentUserId())));
    }

    @PostMapping(value = "/generations", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('CUSTOMER')")
    @Idempotent
    @Operation(summary = "Start a generation: a photo or sourceGenerationId, room type, style, room size, wishes")
    public ResponseEntity<ApiResponse<DesignGenerationDto>> create(
            @RequestParam(value = "photo", required = false) MultipartFile photo,
            @RequestParam(value = "sourceGenerationId", required = false) UUID sourceGenerationId,
            @RequestParam("roomType") String roomType,
            @RequestParam("styleCode") String styleCode,
            @RequestParam("lengthM") BigDecimal lengthM,
            @RequestParam("widthM") BigDecimal widthM,
            @RequestParam("heightM") BigDecimal heightM,
            @RequestParam(value = "prompt", required = false) String prompt) {
        DesignGenerationDto dto = generationService.create(
                securityUtils.getCurrentUserId(),
                new DesignGenerationService.CreateCommand(
                        photo, sourceGenerationId, roomType, styleCode, lengthM, widthM, heightM, prompt));
        return ResponseEntity.accepted().body(ApiResponse.success(dto));
    }

    @GetMapping("/generations")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Own generations, newest first")
    public ResponseEntity<ApiResponse<PageResponse<DesignGenerationListItemDto>>> list(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(
                ApiResponse.success(generationService.list(securityUtils.getCurrentUserId(), page, size)));
    }

    @GetMapping("/generations/{id}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "A generation with materials and links (someone else's one is 404)")
    public ResponseEntity<ApiResponse<DesignGenerationDto>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(generationService.get(securityUtils.getCurrentUserId(), id)));
    }

    @DeleteMapping("/generations/{id}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Delete a finished generation (in progress: 409); the quota is not returned")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        generationService.delete(securityUtils.getCurrentUserId(), id);
        return ResponseEntity.noContent().build();
    }
}
