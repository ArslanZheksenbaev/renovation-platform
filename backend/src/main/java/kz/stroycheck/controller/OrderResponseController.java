package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.CreateOrderResponseRequest;
import kz.stroycheck.dto.OrderDto;
import kz.stroycheck.dto.OrderFeedDto;
import kz.stroycheck.dto.OrderFeedListDto;
import kz.stroycheck.dto.OrderResponseDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.RejectOrderResponseRequest;
import kz.stroycheck.entity.OrderResponseStatus;
import kz.stroycheck.entity.Specialization;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.OrderFeedService;
import kz.stroycheck.service.OrderPublicationService;
import kz.stroycheck.service.OrderResponseService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Publication of orders, the feed for brigades and brigade responses (TZ-4). All endpoints answer 404 when
 * {@code stroycheck.responses.enabled} is off.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Order responses", description = "Order publication, feed and brigade responses")
public class OrderResponseController {

    private final OrderPublicationService publicationService;
    private final OrderFeedService feedService;
    private final OrderResponseService responseService;
    private final SecurityUtils securityUtils;

    @PostMapping("/orders/{id}/publish")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Publish the order: DRAFT -> PUBLISHED")
    public ResponseEntity<ApiResponse<OrderDto>> publish(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(
                publicationService.publish(id, securityUtils.getCurrentUserId()), "Order published"));
    }

    @PostMapping("/orders/{id}/unpublish")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Take the order off publication: PUBLISHED -> DRAFT")
    public ResponseEntity<ApiResponse<OrderDto>> unpublish(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(
                publicationService.unpublish(id, securityUtils.getCurrentUserId()), "Order unpublished"));
    }

    @GetMapping("/orders/feed")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Feed of published orders (verified brigades only)")
    public ResponseEntity<ApiResponse<PageResponse<OrderFeedListDto>>> feed(
            @RequestParam(required = false) String city,
            @RequestParam(required = false) List<Specialization> specializations,
            @RequestParam(defaultValue = "false") boolean anySpecialization,
            @RequestParam(defaultValue = "new") String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.success(feedService.feed(
                securityUtils.getCurrentUserId(), city, specializations, anySpecialization, sort, page, size)));
    }

    @GetMapping("/orders/feed/{id}")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Order card for the brigade (no address, no customer contacts)")
    public ResponseEntity<ApiResponse<OrderFeedDto>> feedCard(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(feedService.card(id, securityUtils.getCurrentUserId())));
    }

    @PostMapping("/orders/{id}/responses")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Create or update the brigade's response to a published order")
    public ResponseEntity<ApiResponse<OrderResponseDto>> respond(
            @PathVariable UUID id, @Valid @RequestBody CreateOrderResponseRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                responseService.submit(id, securityUtils.getCurrentUserId(), request), "Response saved"));
    }

    @PostMapping("/orders/{id}/responses/mine/withdraw")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Withdraw the brigade's response")
    public ResponseEntity<ApiResponse<OrderResponseDto>> withdraw(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(
                responseService.withdraw(id, securityUtils.getCurrentUserId()), "Response withdrawn"));
    }

    @GetMapping("/orders/{id}/responses")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'BRIGADE')")
    @Operation(summary = "Responses of the order: all for the customer, own for a brigade")
    public ResponseEntity<ApiResponse<List<OrderResponseDto>>> list(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(
                responseService.list(id, securityUtils.getCurrentUserId(), securityUtils.getCurrentUserRole())));
    }

    @PostMapping("/orders/{id}/responses/{responseId}/select")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Idempotent
    @Operation(summary = "Choose the response: the brigade is assigned and the order becomes ACTIVE")
    public ResponseEntity<ApiResponse<OrderDto>> select(@PathVariable UUID id, @PathVariable UUID responseId) {
        return ResponseEntity.ok(ApiResponse.success(
                responseService.select(id, responseId, securityUtils.getCurrentUserId()), "Brigade selected"));
    }

    @PostMapping("/orders/{id}/responses/{responseId}/reject")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Reject the response")
    public ResponseEntity<ApiResponse<OrderResponseDto>> reject(
            @PathVariable UUID id,
            @PathVariable UUID responseId,
            @Valid @RequestBody(required = false) RejectOrderResponseRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                responseService.reject(id, responseId, securityUtils.getCurrentUserId(), request),
                "Response rejected"));
    }

    @GetMapping("/responses/mine")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "The brigade's responses to all orders")
    public ResponseEntity<ApiResponse<PageResponse<OrderResponseDto>>> mine(
            @RequestParam(required = false) OrderResponseStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(
                ApiResponse.success(responseService.listMine(securityUtils.getCurrentUserId(), status, page, size)));
    }
}
