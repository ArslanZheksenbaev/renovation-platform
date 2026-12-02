package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import kz.stroycheck.dto.AdminPendingBrigadeDto;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.BrigadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for platform administrators.
 */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Admin", description = "Administrative panel")
public class AdminController {

    private final BrigadeService brigadeService;
    private final SecurityUtils securityUtils;

    @GetMapping("/brigades/pending")
    @Operation(summary = "List of brigades pending verification")
    public ResponseEntity<ApiResponse<PageResponse<AdminPendingBrigadeDto>>> getPendingBrigades(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        PageResponse<AdminPendingBrigadeDto> response = brigadeService.listPendingBrigades(page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PostMapping("/brigades/{brigadeProfileId}/verify")
    @Operation(summary = "Approve brigade profile")
    public ResponseEntity<ApiResponse<Void>> verifyBrigade(@PathVariable UUID brigadeProfileId) {
        brigadeService.verifyBrigade(brigadeProfileId, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(null, "Brigade successfully verified"));
    }
}
