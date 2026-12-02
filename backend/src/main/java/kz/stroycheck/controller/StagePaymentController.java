package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.DisputePaymentRequest;
import kz.stroycheck.dto.OrderPaymentsDto;
import kz.stroycheck.dto.StagePaymentDto;
import kz.stroycheck.entity.PaymentMethod;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.StagePaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * Direct stage payments: the platform records payment facts, money goes straight to the brigade.
 */
@RestController
@RequestMapping("/api/v1/orders/{orderId}")
@RequiredArgsConstructor
@Tag(name = "Stage payments", description = "Direct payments per milestone")
public class StagePaymentController {

    private final StagePaymentService stagePaymentService;
    private final SecurityUtils securityUtils;

    @GetMapping("/payments")
    @Operation(summary = "Payments of the order with progress summary (parties, admin)")
    public ResponseEntity<ApiResponse<OrderPaymentsDto>> getPayments(@PathVariable UUID orderId) {
        return ResponseEntity.ok(
                ApiResponse.success(stagePaymentService.getOrderPayments(orderId, securityUtils.getCurrentUserId())));
    }

    @PostMapping(value = "/milestones/{milestoneId}/payment/mark-paid", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('CUSTOMER')")
    @Idempotent
    @Operation(summary = "Customer: \"Paid\" (receipt optional; CASH is temporarily rejected)")
    public ResponseEntity<ApiResponse<StagePaymentDto>> markPaid(
            @PathVariable UUID orderId,
            @PathVariable UUID milestoneId,
            @RequestParam("method") PaymentMethod method,
            @RequestParam(value = "receipt", required = false) MultipartFile receipt) {
        StagePaymentDto dto =
                stagePaymentService.markPaid(orderId, milestoneId, securityUtils.getCurrentUserId(), method, receipt);
        return ResponseEntity.ok(ApiResponse.success(dto, "Payment marked as paid"));
    }

    @PostMapping("/milestones/{milestoneId}/payment/confirm")
    @PreAuthorize("hasRole('BRIGADE')")
    @Idempotent
    @Operation(summary = "Brigade: \"Received\"")
    public ResponseEntity<ApiResponse<StagePaymentDto>> confirm(
            @PathVariable UUID orderId, @PathVariable UUID milestoneId) {
        StagePaymentDto dto = stagePaymentService.confirm(orderId, milestoneId, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(dto, "Payment confirmed"));
    }

    @PostMapping("/milestones/{milestoneId}/payment/dispute")
    @PreAuthorize("hasRole('BRIGADE')")
    @Idempotent
    @Operation(summary = "Brigade: \"Not received\" — opens a PAYMENT dispute")
    public ResponseEntity<ApiResponse<StagePaymentDto>> dispute(
            @PathVariable UUID orderId,
            @PathVariable UUID milestoneId,
            @Valid @RequestBody DisputePaymentRequest request) {
        StagePaymentDto dto =
                stagePaymentService.dispute(orderId, milestoneId, securityUtils.getCurrentUserId(), request.reason());
        return ResponseEntity.ok(ApiResponse.success(dto, "Payment dispute opened"));
    }

    @GetMapping("/milestones/{milestoneId}/payment/receipt")
    @Operation(summary = "Presigned URL of the receipt (parties, admin)")
    public ResponseEntity<ApiResponse<Map<String, String>>> receipt(
            @PathVariable UUID orderId, @PathVariable UUID milestoneId) {
        String url = stagePaymentService.getReceiptUrl(orderId, milestoneId, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(Map.of("url", url)));
    }
}
