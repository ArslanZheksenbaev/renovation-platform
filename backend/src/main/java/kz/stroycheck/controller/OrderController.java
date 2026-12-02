package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.AcceptOrderRequest;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.AssignBrigadeRequest;
import kz.stroycheck.dto.CancelOrderRequest;
import kz.stroycheck.dto.CreateOrderRequest;
import kz.stroycheck.dto.OrderDto;
import kz.stroycheck.dto.OrderListDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.ParsedMilestoneDto;
import kz.stroycheck.dto.UpdateOrderRequest;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.ContractParserService;
import kz.stroycheck.service.OrderService;
import kz.stroycheck.service.StorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST controller for order management.
 */
@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
@Tag(name = "Orders", description = "Order management")
public class OrderController {

    private final OrderService orderService;
    private final ContractParserService contractParserService;
    private final StorageService storageService;
    private final MinioConfig minioConfig;
    private final SecurityUtils securityUtils;

    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Create new order")
    @Idempotent
    public ResponseEntity<ApiResponse<OrderDto>> createOrder(@Valid @RequestBody CreateOrderRequest request) {
        OrderDto order = orderService.createOrder(securityUtils.getCurrentUserId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(order, "Order created"));
    }

    @GetMapping
    @Operation(summary = "List of current user's orders")
    public ResponseEntity<ApiResponse<PageResponse<OrderListDto>>> listOrders(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        String userRole = role != null ? role.toUpperCase() : securityUtils.getCurrentUserRole();
        PageResponse<OrderListDto> response =
                orderService.listOrders(securityUtils.getCurrentUserId(), userRole, status, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Order details")
    public ResponseEntity<ApiResponse<OrderDto>> getOrder(@PathVariable UUID id) {
        OrderDto order = orderService.getOrderById(id, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(order));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Order update (DRAFT only)")
    public ResponseEntity<ApiResponse<OrderDto>> updateOrder(
            @PathVariable UUID id, @RequestBody UpdateOrderRequest request) {
        OrderDto order = orderService.updateOrder(id, securityUtils.getCurrentUserId(), request);
        return ResponseEntity.ok(ApiResponse.success(order, "Order updated"));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Delete order (DRAFT only)")
    public ResponseEntity<ApiResponse<Void>> deleteOrder(@PathVariable UUID id) {
        orderService.deleteOrder(id, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(null, "Order deleted"));
    }

    @PostMapping("/{id}/assign-brigade")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Assign brigade to order")
    public ResponseEntity<ApiResponse<OrderDto>> assignBrigade(
            @PathVariable UUID id, @Valid @RequestBody AssignBrigadeRequest request) {
        OrderDto order = orderService.assignBrigade(id, securityUtils.getCurrentUserId(), request);
        return ResponseEntity.ok(ApiResponse.success(order, "Brigade assigned"));
    }

    @PostMapping("/{id}/accept")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Brigade accepts the order")
    public ResponseEntity<ApiResponse<OrderDto>> acceptOrder(
            @PathVariable UUID id, @Valid @RequestBody AcceptOrderRequest request) {
        OrderDto order = orderService.acceptOrder(id, securityUtils.getCurrentUserId(), request.milestonesRevision());
        return ResponseEntity.ok(ApiResponse.success(order, "Order accepted"));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Brigade rejects the order")
    public ResponseEntity<ApiResponse<OrderDto>> rejectOrder(@PathVariable UUID id) {
        OrderDto order = orderService.rejectOrder(id, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(order, "Order rejected"));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Cancel order")
    public ResponseEntity<ApiResponse<OrderDto>> cancelOrder(
            @PathVariable UUID id, @RequestBody(required = false) CancelOrderRequest request) {
        OrderDto order = orderService.cancelOrder(id, securityUtils.getCurrentUserId(), request);
        return ResponseEntity.ok(ApiResponse.success(order, "Order cancelled"));
    }

    @PostMapping(value = "/{id}/contract", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "PDF contract upload")
    public ResponseEntity<ApiResponse<OrderDto>> uploadContract(
            @PathVariable UUID id, @RequestParam("file") MultipartFile file) {
        String key = storageService.upload(minioConfig.getBuckets().getDocuments(), file, "contracts");
        String url = storageService.getPresignedUrl(minioConfig.getBuckets().getDocuments(), key);
        OrderDto order = orderService.setContractUrl(id, securityUtils.getCurrentUserId(), url);
        return ResponseEntity.ok(ApiResponse.success(order, "Contract uploaded"));
    }

    @PostMapping(value = "/{id}/parse-contract", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "AI-based contract parsing into milestones")
    public ResponseEntity<ApiResponse<List<ParsedMilestoneDto>>> parseContract(
            @PathVariable UUID id, @RequestParam("file") MultipartFile file) {
        List<ParsedMilestoneDto> milestones = contractParserService.parseContract(file);
        return ResponseEntity.ok(ApiResponse.success(milestones, "Contract parsed"));
    }
}
