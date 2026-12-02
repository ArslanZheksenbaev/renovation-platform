package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.BrigadeDto;
import kz.stroycheck.dto.BrigadeListDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.UpdateBrigadeRequest;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.BrigadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST controller for brigade catalog and profile management.
 */
@RestController
@RequestMapping("/api/v1/brigades")
@RequiredArgsConstructor
@Tag(name = "Brigades", description = "Brigade catalog and profiles")
public class BrigadeController {

    private final BrigadeService brigadeService;
    private final kz.stroycheck.service.ReviewService reviewService;
    private final SecurityUtils securityUtils;

    @GetMapping
    @Operation(summary = "Brigade catalog (public)")
    public ResponseEntity<ApiResponse<PageResponse<BrigadeListDto>>> listBrigades(
            @RequestParam(required = false) String city,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageResponse<BrigadeListDto> response = brigadeService.listBrigades(city, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Own brigade profile (for the profile editor)")
    public ResponseEntity<ApiResponse<BrigadeDto>> getMyProfile() {
        return ResponseEntity.ok(
                ApiResponse.success(brigadeService.getBrigadeByUserId(securityUtils.getCurrentUserId())));
    }

    @GetMapping("/by-user/{userId}")
    @Operation(summary = "Brigade profile by the brigade's user ID (public; orders reference brigades by user ID)")
    public ResponseEntity<ApiResponse<BrigadeDto>> getBrigadeByUser(@PathVariable UUID userId) {
        return ResponseEntity.ok(ApiResponse.success(brigadeService.getBrigadeByUserId(userId)));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Brigade profile (public)")
    public ResponseEntity<ApiResponse<BrigadeDto>> getBrigade(@PathVariable UUID id) {
        BrigadeDto brigade = brigadeService.getBrigadeById(id);
        return ResponseEntity.ok(ApiResponse.success(brigade));
    }

    @GetMapping("/{id}/reviews")
    @Operation(summary = "Get reviews for a brigade")
    public ResponseEntity<ApiResponse<PageResponse<kz.stroycheck.dto.ReviewDto>>> getBrigadeReviews(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        BrigadeDto brigade = brigadeService.getBrigadeById(id);
        PageResponse<kz.stroycheck.dto.ReviewDto> response =
                reviewService.getReviewsForUser(brigade.userId(), page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PutMapping("/me")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Update own brigade profile")
    public ResponseEntity<ApiResponse<BrigadeDto>> updateMyProfile(@RequestBody UpdateBrigadeRequest request) {
        BrigadeDto brigade = brigadeService.updateMyProfile(securityUtils.getCurrentUserId(), request);
        return ResponseEntity.ok(ApiResponse.success(brigade, "Profile updated"));
    }

    @PostMapping(value = "/me/docs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Upload verification documents")
    public ResponseEntity<ApiResponse<BrigadeDto>> uploadDocs(@RequestParam("files") List<MultipartFile> files) {
        BrigadeDto brigade = brigadeService.uploadVerificationDocs(securityUtils.getCurrentUserId(), files);
        return ResponseEntity.ok(ApiResponse.success(brigade, "Documents uploaded"));
    }

    @PutMapping("/{id}/verify")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Brigade verification (admin only)")
    public ResponseEntity<ApiResponse<BrigadeDto>> verifyBrigade(@PathVariable UUID id) {
        BrigadeDto brigade = brigadeService.verifyBrigade(id, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(brigade, "Brigade verified"));
    }
}
