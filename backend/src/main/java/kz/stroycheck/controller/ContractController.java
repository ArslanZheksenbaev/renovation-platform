package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.ApproveContractRequest;
import kz.stroycheck.dto.ContractChangeDto;
import kz.stroycheck.dto.ContractDto;
import kz.stroycheck.dto.ReopenContractRequest;
import kz.stroycheck.dto.SignContractRequest;
import kz.stroycheck.dto.UpdateContractRequest;
import kz.stroycheck.entity.ContractStatus;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.ContractHistoryService;
import kz.stroycheck.service.ContractService;
import kz.stroycheck.service.ContractSigningService;
import kz.stroycheck.service.ContractWorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Contracts: draft, negotiation (edit / approve / reopen / history), PDF and SMS signing (TZ-3).
 */
@RestController
@RequestMapping("/api/v1/orders/{orderId}/contracts")
@RequiredArgsConstructor
@Tag(name = "Contracts", description = "Contract negotiation, PDF generation and SMS signing")
public class ContractController {

    private final ContractService contractService;
    private final ContractSigningService contractSigningService;
    private final ContractWorkflowService contractWorkflowService;
    private final ContractHistoryService contractHistoryService;
    private final SecurityUtils securityUtils;

    @PostMapping(value = "")
    @Idempotent
    @Operation(summary = "Create an empty contract draft for an order")
    public ResponseEntity<ApiResponse<ContractDto>> createDraftContract(@PathVariable UUID orderId) {

        UUID userId = securityUtils.getCurrentUserId();
        ContractDto contract = contractService.createDraftContract(orderId, userId);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(contract, "Draft contract created. Parties can now fill their fields."));
    }

    @PatchMapping("/{contractId}")
    @Operation(summary = "Edit the contract draft (TZ-3): own requisites and shared terms; resets approvals")
    public ResponseEntity<ApiResponse<ContractDto>> updateContract(
            @PathVariable UUID orderId,
            @PathVariable UUID contractId,
            @Valid @RequestBody UpdateContractRequest request) {

        UUID userId = securityUtils.getCurrentUserId();
        ContractDto result = contractWorkflowService.update(orderId, contractId, userId, request);
        return ResponseEntity.ok(ApiResponse.success(result, "Contract updated"));
    }

    @PostMapping("/{contractId}/approve")
    @Idempotent
    @Operation(summary = "Approve the current revision; when both parties approved it, the PDF is generated")
    public ResponseEntity<ApiResponse<ContractDto>> approveContract(
            @PathVariable UUID orderId,
            @PathVariable UUID contractId,
            @Valid @RequestBody ApproveContractRequest request) {

        UUID userId = securityUtils.getCurrentUserId();
        ContractDto result = contractWorkflowService.approve(orderId, contractId, userId, request.revision());
        return ResponseEntity.ok(ApiResponse.success(result, "Contract approved"));
    }

    @PostMapping("/{contractId}/reopen")
    @Idempotent
    @Operation(summary = "Return the contract to negotiation before it is fully signed; signatures are reset")
    public ResponseEntity<ApiResponse<ContractDto>> reopenContract(
            @PathVariable UUID orderId,
            @PathVariable UUID contractId,
            @Valid @RequestBody ReopenContractRequest request) {

        UUID userId = securityUtils.getCurrentUserId();
        ContractDto result = contractWorkflowService.reopen(orderId, contractId, userId, request.reason());
        return ResponseEntity.ok(ApiResponse.success(result, "Contract returned to negotiation"));
    }

    @GetMapping("/{contractId}/changes")
    @Operation(summary = "Contract history: edits with diff, approvals, reopenings and signatures")
    public ResponseEntity<ApiResponse<List<ContractChangeDto>>> getChanges(
            @PathVariable UUID orderId, @PathVariable UUID contractId) {

        UUID userId = securityUtils.getCurrentUserId();
        return ResponseEntity.ok(ApiResponse.success(contractHistoryService.list(orderId, contractId, userId)));
    }

    @GetMapping("/{contractId}")
    @Operation(summary = "Get contract details")
    public ResponseEntity<ApiResponse<ContractDto>> getContract(
            @PathVariable UUID orderId, @PathVariable UUID contractId) {

        UUID userId = securityUtils.getCurrentUserId();
        ContractDto contract = contractService.getContract(orderId, userId, contractId);

        return ResponseEntity.ok(ApiResponse.success(contract));
    }

    @GetMapping
    @Operation(summary = "List contracts for an order")
    public ResponseEntity<ApiResponse<List<ContractDto>>> listContracts(@PathVariable UUID orderId) {

        UUID userId = securityUtils.getCurrentUserId();
        List<ContractDto> contracts = contractService.listContracts(orderId, userId);

        return ResponseEntity.ok(ApiResponse.success(contracts));
    }

    @PostMapping("/{contractId}/sign/request")
    @Operation(summary = "Request SMS code for contract signing")
    public ResponseEntity<ApiResponse<SignRequestResponse>> requestSignature(
            @PathVariable UUID orderId, @PathVariable UUID contractId) {

        UUID userId = securityUtils.getCurrentUserId();
        String message = contractSigningService.requestSignature(contractId, userId);

        return ResponseEntity.ok(ApiResponse.success(new SignRequestResponse(message), "SMS code sent"));
    }

    @PostMapping("/{contractId}/sign/verify")
    @Operation(summary = "Verify SMS code and sign contract")
    @Idempotent
    public ResponseEntity<ApiResponse<ContractDto>> verifySignature(
            @PathVariable UUID orderId,
            @PathVariable UUID contractId,
            @Valid @RequestBody SignContractRequest request,
            HttpServletRequest httpRequest) {

        UUID userId = securityUtils.getCurrentUserId();
        ContractDto result = contractSigningService.verifySignature(
                contractId,
                userId,
                request.smsCode(),
                new ContractSigningService.SignatureContext(
                        clientIp(httpRequest), httpRequest.getHeader("User-Agent")));

        String message = result.status() == ContractStatus.FULLY_SIGNED
                ? "Contract fully signed by both parties"
                : "Contract signed successfully";

        return ResponseEntity.ok(ApiResponse.success(result, message));
    }

    @GetMapping("/{contractId}/pdf")
    @Operation(summary = "Get contract PDF download URL")
    public ResponseEntity<ApiResponse<PdfUrlResponse>> getPdfUrl(
            @PathVariable UUID orderId, @PathVariable UUID contractId) {

        UUID userId = securityUtils.getCurrentUserId();
        String freshUrl = contractService.getContractPdfUrl(orderId, userId, contractId);

        return ResponseEntity.ok(ApiResponse.success(new PdfUrlResponse(freshUrl)));
    }

    /** First address of X-Forwarded-For (behind a proxy), otherwise the socket address. */
    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    // ── Response DTOs ──────────────────────────────────────────

    record SignRequestResponse(String message) {}

    record PdfUrlResponse(String pdfUrl) {}
}
