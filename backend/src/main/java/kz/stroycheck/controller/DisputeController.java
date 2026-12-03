package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import kz.stroycheck.dto.*;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.DisputeService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for disputes.
 */
@RestController
@RequestMapping("/api/v1/disputes")
@RequiredArgsConstructor
@Tag(name = "Disputes", description = "Dispute management (arbitration)")
public class DisputeController {

    private final DisputeService disputeService;
    private final SecurityUtils securityUtils;

    @GetMapping
    @Operation(summary = "List of disputes (role-based)")
    public ResponseEntity<ApiResponse<PageResponse<DisputeDto>>> listDisputes(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        PageResponse<DisputeDto> response = disputeService.listDisputes(
                securityUtils.getCurrentUserId(), securityUtils.getCurrentUserRole(), page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Dispute details")
    public ResponseEntity<ApiResponse<DisputeDto>> getDispute(@PathVariable UUID id) {
        DisputeDto dispute =
                disputeService.getDispute(id, securityUtils.getCurrentUserId(), securityUtils.getCurrentUserRole());
        return ResponseEntity.ok(ApiResponse.success(dispute));
    }

    @PostMapping("/{id}/messages")
    @Operation(summary = "Send a message to the dispute chat")
    public ResponseEntity<ApiResponse<DisputeMessageDto>> sendMessage(
            @PathVariable UUID id, @Valid @RequestBody SendMessageRequest request) {
        DisputeMessageDto message = disputeService.sendMessage(
                id, securityUtils.getCurrentUserId(), securityUtils.getCurrentUserRole(), request);
        return ResponseEntity.ok(ApiResponse.success(message, "Message sent"));
    }

    @PostMapping("/{id}/resolve")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Resolve dispute (moderators only)")
    public ResponseEntity<ApiResponse<DisputeDto>> resolveDispute(
            @PathVariable UUID id, @Valid @RequestBody ResolveDisputeRequest request) {
        DisputeDto dispute = disputeService.resolveDispute(id, securityUtils.getCurrentUserId(), request);
        return ResponseEntity.ok(ApiResponse.success(dispute, "Dispute resolved"));
    }
}
