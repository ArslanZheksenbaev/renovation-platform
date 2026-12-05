package kz.stroycheck.design.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.dto.GrantSubscriptionRequest;
import kz.stroycheck.design.dto.RevokeSubscriptionRequest;
import kz.stroycheck.design.dto.SubscriptionDto;
import kz.stroycheck.design.service.DesignPlanService;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Manual issue and revoke of PRO by an admin (TZ-9, p. 5.7): there is no payment integration. */
@RestController
@RequestMapping("/api/v1/admin/design/subscriptions")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin: design subscriptions", description = "Manual PRO plan for the design generation")
@ConditionalOnProperty(prefix = DesignProperties.PREFIX, name = "enabled", havingValue = "true", matchIfMissing = true)
public class AdminDesignSubscriptionController {

    private final DesignPlanService planService;
    private final SecurityUtils securityUtils;

    @PostMapping
    @Operation(summary = "Issue PRO to a customer (starts when the current subscription ends)")
    public ResponseEntity<ApiResponse<SubscriptionDto>> grant(@Valid @RequestBody GrantSubscriptionRequest request) {
        SubscriptionDto dto =
                planService.grant(securityUtils.getCurrentUserId(), request.email(), request.days(), request.comment());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(dto, "PRO issued"));
    }

    @GetMapping
    @Operation(summary = "Subscriptions of the user with the email")
    public ResponseEntity<ApiResponse<List<SubscriptionDto>>> list(@RequestParam("email") String email) {
        return ResponseEntity.ok(ApiResponse.success(planService.list(email)));
    }

    @PostMapping("/{id}/revoke")
    @Operation(summary = "Revoke a subscription")
    public ResponseEntity<ApiResponse<SubscriptionDto>> revoke(
            @PathVariable UUID id, @RequestBody(required = false) @Valid RevokeSubscriptionRequest request) {
        String comment = request == null ? null : request.comment();
        return ResponseEntity.ok(ApiResponse.success(planService.revoke(id, comment), "PRO revoked"));
    }
}
