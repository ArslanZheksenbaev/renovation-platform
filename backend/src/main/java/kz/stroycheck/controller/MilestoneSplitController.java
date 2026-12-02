package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.config.ResponsesProperties;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.CreateSplitProposalRequest;
import kz.stroycheck.dto.RejectSplitProposalRequest;
import kz.stroycheck.dto.SplitPolicyDto;
import kz.stroycheck.dto.SplitProposalDto;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.MilestoneSplitPolicy;
import kz.stroycheck.service.MilestoneSplitService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Negotiation of the milestone split before the brigade accepts the order.
 */
@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
@Tag(name = "Milestone split", description = "Brigade's counter-proposals of milestone amounts")
public class MilestoneSplitController {

    private final MilestoneSplitService splitService;
    private final MilestoneSplitPolicy splitPolicy;
    private final ResponsesProperties responsesProperties;
    private final SecurityUtils securityUtils;

    @GetMapping("/split-policy")
    @Operation(summary = "Limits on how the order amount may be split between milestones")
    public ResponseEntity<ApiResponse<SplitPolicyDto>> policy() {
        return ResponseEntity.ok(ApiResponse.success(splitPolicy
                .describe()
                .withResponses(responsesProperties.isEnabled(), responsesProperties.getMaxPerOrder())));
    }

    @GetMapping("/{orderId}/split-proposals")
    @Operation(summary = "Split proposals of the order, newest first")
    public ResponseEntity<ApiResponse<List<SplitProposalDto>>> list(@PathVariable UUID orderId) {
        return ResponseEntity.ok(ApiResponse.success(splitService.list(orderId, securityUtils.getCurrentUserId())));
    }

    @PostMapping("/{orderId}/split-proposals")
    @PreAuthorize("hasRole('BRIGADE')")
    @Idempotent
    @Operation(summary = "Brigade proposes other milestone amounts (order in PENDING_BRIGADE)")
    public ResponseEntity<ApiResponse<SplitProposalDto>> propose(
            @PathVariable UUID orderId, @Valid @RequestBody CreateSplitProposalRequest request) {
        SplitProposalDto dto = splitService.propose(orderId, securityUtils.getCurrentUserId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(dto, "Proposal sent"));
    }

    @PostMapping("/{orderId}/split-proposals/{proposalId}/accept")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Idempotent
    @Operation(summary = "Customer accepts the proposal: milestones are updated and the order becomes ACTIVE")
    public ResponseEntity<ApiResponse<SplitProposalDto>> accept(
            @PathVariable UUID orderId, @PathVariable UUID proposalId) {
        SplitProposalDto dto = splitService.accept(orderId, proposalId, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(dto, "Proposal accepted"));
    }

    @PostMapping("/{orderId}/split-proposals/{proposalId}/reject")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Customer rejects the proposal")
    public ResponseEntity<ApiResponse<SplitProposalDto>> reject(
            @PathVariable UUID orderId,
            @PathVariable UUID proposalId,
            @Valid @RequestBody(required = false) RejectSplitProposalRequest request) {
        SplitProposalDto dto = splitService.reject(orderId, proposalId, securityUtils.getCurrentUserId(), request);
        return ResponseEntity.ok(ApiResponse.success(dto, "Proposal rejected"));
    }
}
