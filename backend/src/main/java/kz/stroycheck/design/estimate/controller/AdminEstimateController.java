package kz.stroycheck.design.estimate.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.util.List;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ImportHistoryDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ImportResultDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ItemDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ManualPriceRequest;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.ParserPriceDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.RegionDto;
import kz.stroycheck.design.estimate.dto.AdminEstimateDtos.RegionRequest;
import kz.stroycheck.design.estimate.entity.EstimateItemKind;
import kz.stroycheck.design.estimate.service.EstimateAdminService;
import kz.stroycheck.design.estimate.service.ParserPriceImportService;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** Administration of the estimate prices (TZ-10, p. 5.4). */
@RestController
@RequestMapping("/api/v1/admin/estimate")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Admin estimate", description = "Estimate items, parser prices and city coefficients")
public class AdminEstimateController {

    private final EstimateAdminService adminService;
    private final ParserPriceImportService importService;
    private final SecurityUtils securityUtils;

    @GetMapping("/items")
    @Operation(summary = "Items of the estimate with the price in force and its source")
    public ResponseEntity<ApiResponse<List<ItemDto>>> items(
            @RequestParam(required = false) EstimateItemKind kind, @RequestParam(required = false) String q) {
        return ResponseEntity.ok(ApiResponse.success(adminService.listItems(kind, q)));
    }

    @PatchMapping("/items/{code}")
    @Operation(summary = "Set the manual price of an item (null removes it)")
    public ResponseEntity<ApiResponse<ItemDto>> setManualPrice(
            @PathVariable String code, @RequestBody ManualPriceRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                adminService.setManualPrice(code, request.manualPrice(), securityUtils.getCurrentUserId())));
    }

    @GetMapping("/parser-prices")
    @Operation(summary = "Current parser prices by category, with the shops and the outdated flag")
    public ResponseEntity<ApiResponse<List<ParserPriceDto>>> parserPrices() {
        return ResponseEntity.ok(ApiResponse.success(adminService.listParserPrices()));
    }

    @PostMapping(value = "/price-imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Import summary.json (and run_meta.json) of the parser; dryRun (default true) only previews")
    public ResponseEntity<ApiResponse<ImportResultDto>> importPrices(
            @RequestParam("summary") MultipartFile summary,
            @RequestParam(value = "meta", required = false) MultipartFile meta,
            @RequestParam(value = "dryRun", defaultValue = "true") boolean dryRun) {
        ImportResultDto result = importService.importRun(
                bytes(summary), meta == null ? null : bytes(meta), dryRun, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    @GetMapping("/price-imports")
    @Operation(summary = "History of the parser imports, newest first")
    public ResponseEntity<ApiResponse<List<ImportHistoryDto>>> imports() {
        return ResponseEntity.ok(ApiResponse.success(adminService.listImports()));
    }

    @GetMapping("/regions")
    @Operation(summary = "City coefficients of the prices ('*' is the other cities)")
    public ResponseEntity<ApiResponse<List<RegionDto>>> regions() {
        return ResponseEntity.ok(ApiResponse.success(adminService.listRegions()));
    }

    @PutMapping("/regions/{city}")
    @Operation(summary = "Set the coefficients of a city (0.50 - 2.00)")
    public ResponseEntity<ApiResponse<RegionDto>> saveRegion(
            @PathVariable String city, @RequestBody RegionRequest request) {
        return ResponseEntity.ok(
                ApiResponse.success(adminService.saveRegion(city, request.materialsCoef(), request.worksCoef())));
    }

    private static byte[] bytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.ESTIMATE_INVALID_IMPORT, "The file cannot be read");
        }
    }
}
