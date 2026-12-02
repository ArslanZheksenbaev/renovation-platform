package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.BrigadeRequisitesDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.StagePaymentDto;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.StagePaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * Payment history of the current user and brigade payment requisites.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Stage payments", description = "Direct payments per milestone")
public class PaymentProfileController {

    private final StagePaymentService stagePaymentService;
    private final SecurityUtils securityUtils;

    @GetMapping("/users/me/payments")
    @Operation(summary = "Payment history of the current user (as customer or brigade)")
    public ResponseEntity<ApiResponse<PageResponse<StagePaymentDto>>> myPayments(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(
                ApiResponse.success(stagePaymentService.getMyPayments(securityUtils.getCurrentUserId(), page, size)));
    }

    @GetMapping("/brigades/me/requisites")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Own payment requisites (Kaspi phone, IBAN)")
    public ResponseEntity<ApiResponse<BrigadeRequisitesDto>> getRequisites() {
        return ResponseEntity.ok(
                ApiResponse.success(stagePaymentService.getMyRequisites(securityUtils.getCurrentUserId())));
    }

    @PutMapping("/brigades/me/requisites")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Update own payment requisites")
    public ResponseEntity<ApiResponse<BrigadeRequisitesDto>> updateRequisites(
            @Valid @RequestBody BrigadeRequisitesDto request) {
        return ResponseEntity.ok(ApiResponse.success(
                stagePaymentService.updateMyRequisites(securityUtils.getCurrentUserId(), request),
                "Requisites updated"));
    }
}
