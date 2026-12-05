package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.CreateMilestoneRequest;
import kz.stroycheck.dto.CriterionDto;
import kz.stroycheck.dto.CriterionProposalRequest;
import kz.stroycheck.dto.CriterionRequest;
import kz.stroycheck.dto.DisputeMilestoneRequest;
import kz.stroycheck.dto.MilestoneDto;
import kz.stroycheck.dto.MilestoneEventDto;
import kz.stroycheck.dto.ReviewMilestoneRequest;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.MilestoneService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST controller for order milestones.
 */
@RestController
@RequestMapping("/api/v1/orders/{orderId}/milestones")
@RequiredArgsConstructor
@Tag(name = "Milestones", description = "Order milestones management")
public class MilestoneController {

    private final MilestoneService milestoneService;
    private final kz.stroycheck.service.CriteriaService criteriaService;
    private final kz.stroycheck.service.MilestoneEventService eventService;
    private final SecurityUtils securityUtils;

    @GetMapping
    @Operation(summary = "Get all order milestones")
    public ResponseEntity<ApiResponse<List<MilestoneDto>>> getMilestones(@PathVariable UUID orderId) {
        List<MilestoneDto> milestones = milestoneService.getMilestones(orderId, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(milestones));
    }

    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Create milestones (overwrites current ones)")
    public ResponseEntity<ApiResponse<List<MilestoneDto>>> createMilestones(
            @PathVariable UUID orderId, @Valid @RequestBody List<CreateMilestoneRequest> requests) {
        List<MilestoneDto> milestones =
                milestoneService.createMilestones(orderId, securityUtils.getCurrentUserId(), requests);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(milestones, "Milestones created"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get milestone by ID")
    public ResponseEntity<ApiResponse<MilestoneDto>> getMilestone(@PathVariable UUID orderId, @PathVariable UUID id) {
        MilestoneDto milestone = milestoneService.getMilestoneById(orderId, id, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(milestone));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Submit milestone (brigade)")
    public ResponseEntity<ApiResponse<MilestoneDto>> submitMilestone(
            @PathVariable UUID orderId, @PathVariable UUID id) {
        MilestoneDto milestone = milestoneService.submitMilestone(orderId, id, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(milestone, "Milestone submitted for review"));
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Accept milestone (customer)")
    public ResponseEntity<ApiResponse<MilestoneDto>> confirmMilestone(
            @PathVariable UUID orderId, @PathVariable UUID id) {
        MilestoneDto milestone = milestoneService.confirmMilestone(orderId, id, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(milestone, "Milestone accepted"));
    }

    @PostMapping("/{id}/review")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Idempotent
    @Operation(summary = "Check acceptance criteria (customer): all MET → CONFIRMED, any NOT_MET → REWORK")
    public ResponseEntity<ApiResponse<MilestoneDto>> reviewMilestone(
            @PathVariable UUID orderId, @PathVariable UUID id, @Valid @RequestBody ReviewMilestoneRequest request) {
        MilestoneDto milestone =
                milestoneService.reviewMilestone(orderId, id, securityUtils.getCurrentUserId(), request);
        return ResponseEntity.ok(ApiResponse.success(milestone, "Milestone reviewed"));
    }

    @GetMapping("/{id}/criteria")
    @Operation(summary = "Acceptance criteria of the milestone")
    public ResponseEntity<ApiResponse<List<CriterionDto>>> getCriteria(
            @PathVariable UUID orderId, @PathVariable UUID id) {
        return ResponseEntity.ok(
                ApiResponse.success(criteriaService.getCriteria(orderId, id, securityUtils.getCurrentUserId())));
    }

    @PutMapping("/{id}/criteria")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Replace acceptance criteria (customer, before the contract is signed)")
    public ResponseEntity<ApiResponse<List<CriterionDto>>> replaceCriteria(
            @PathVariable UUID orderId, @PathVariable UUID id, @Valid @RequestBody List<CriterionRequest> criteria) {
        return ResponseEntity.ok(ApiResponse.success(
                criteriaService.replaceCriteria(orderId, id, securityUtils.getCurrentUserId(), criteria),
                "Criteria updated"));
    }

    @PostMapping("/{id}/criteria/proposals")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Propose a criteria change or a new criterion (brigade, before the contract is signed)")
    public ResponseEntity<ApiResponse<CriterionDto>> proposeCriterion(
            @PathVariable UUID orderId, @PathVariable UUID id, @Valid @RequestBody CriterionProposalRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                criteriaService.propose(orderId, id, securityUtils.getCurrentUserId(), request), "Proposal sent"));
    }

    @PostMapping("/{id}/criteria/{criterionId}/accept")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Accept the brigade's proposal (customer)")
    public ResponseEntity<ApiResponse<CriterionDto>> acceptProposal(
            @PathVariable UUID orderId, @PathVariable UUID id, @PathVariable UUID criterionId) {
        return ResponseEntity.ok(ApiResponse.success(
                criteriaService.acceptProposal(orderId, id, criterionId, securityUtils.getCurrentUserId()),
                "Proposal accepted"));
    }

    @PostMapping("/{id}/criteria/{criterionId}/reject")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Reject the brigade's proposal (customer)")
    public ResponseEntity<ApiResponse<Void>> rejectProposal(
            @PathVariable UUID orderId, @PathVariable UUID id, @PathVariable UUID criterionId) {
        criteriaService.rejectProposal(orderId, id, criterionId, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(null, "Proposal rejected"));
    }

    @GetMapping("/{id}/events")
    @Operation(summary = "Append-only journal of the milestone (parties, admin)")
    public ResponseEntity<ApiResponse<List<MilestoneEventDto>>> getEvents(
            @PathVariable UUID orderId, @PathVariable UUID id) {
        return ResponseEntity.ok(
                ApiResponse.success(eventService.getEvents(orderId, id, securityUtils.getCurrentUserId())));
    }

    @PostMapping("/{id}/dispute")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'BRIGADE')")
    @Operation(summary = "Open dispute: customer from SUBMITTED, brigade from REWORK")
    public ResponseEntity<ApiResponse<MilestoneDto>> disputeMilestone(
            @PathVariable UUID orderId, @PathVariable UUID id, @Valid @RequestBody DisputeMilestoneRequest request) {
        MilestoneDto milestone =
                milestoneService.disputeMilestone(orderId, id, securityUtils.getCurrentUserId(), request);
        return ResponseEntity.ok(ApiResponse.success(milestone, "Dispute opened"));
    }

    @PostMapping(value = "/{id}/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('BRIGADE', 'CUSTOMER')")
    @Operation(summary = "Upload photos: brigade (PENDING/REWORK, optionally for a criterion) or customer evidence")
    public ResponseEntity<ApiResponse<MilestoneDto>> uploadMedia(
            @PathVariable UUID orderId,
            @PathVariable UUID id,
            @RequestParam("files") List<MultipartFile> files,
            @RequestParam(value = "criterionId", required = false) UUID criterionId) {
        MilestoneDto milestone =
                milestoneService.uploadMedia(orderId, id, securityUtils.getCurrentUserId(), files, criterionId);
        return ResponseEntity.ok(ApiResponse.success(milestone, "Media uploaded"));
    }
}
