package kz.stroycheck.design.estimate.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.estimate.dto.EstimateDto;
import kz.stroycheck.design.estimate.dto.EstimateOptionsDto;
import kz.stroycheck.design.estimate.dto.EstimateUpdateRequest;
import kz.stroycheck.design.estimate.service.DesignEstimateService;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Estimate by the generated design (TZ-10, p. 5.1 - 5.3). */
@RestController
@RequestMapping("/api/v1/design")
@PreAuthorize("hasRole('CUSTOMER')")
@RequiredArgsConstructor
@Tag(name = "Design estimate", description = "Estimate of materials and works by a generated design")
@ConditionalOnProperty(prefix = DesignProperties.PREFIX, name = "enabled", havingValue = "true", matchIfMissing = true)
public class DesignEstimateController {

    private final DesignEstimateService estimateService;
    private final SecurityUtils securityUtils;

    @GetMapping("/estimate/options")
    @Operation(summary = "Values of the estimate form: cities, tiers, room conditions, price date and shops")
    public ResponseEntity<ApiResponse<EstimateOptionsDto>> options() {
        return ResponseEntity.ok(ApiResponse.success(estimateService.options(securityUtils.getCurrentUserId())));
    }

    @GetMapping("/generations/{id}/estimate")
    @Operation(
            summary = "The saved estimate of an own generation (ESTIMATE_404 if not calculated, someone else's: 404)")
    public ResponseEntity<ApiResponse<EstimateDto>> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(estimateService.get(securityUtils.getCurrentUserId(), id)));
    }

    @PutMapping("/generations/{id}/estimate")
    @Operation(
            summary = "Calculate or recalculate the estimate; the body (params, version) is optional,"
                    + " the generation must be DONE (409 ESTIMATE_001), a stale version is 409 ESTIMATE_003")
    public ResponseEntity<ApiResponse<EstimateDto>> put(
            @PathVariable UUID id, @RequestBody(required = false) EstimateUpdateRequest request) {
        return ResponseEntity.ok(
                ApiResponse.success(estimateService.put(securityUtils.getCurrentUserId(), id, request)));
    }
}
