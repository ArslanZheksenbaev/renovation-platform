package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.annotation.Idempotent;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.OrderChatSummaryDto;
import kz.stroycheck.dto.OrderMessageDto;
import kz.stroycheck.dto.OrderMessagesPageDto;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.OrderChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * Conversation between the customer and the assigned brigade of an order (TZ-8).
 */
@RestController
@RequestMapping("/api/v1/orders/{orderId}/chat")
@RequiredArgsConstructor
@Tag(name = "Order chat", description = "Conversation of the customer and the assigned brigade")
public class OrderChatController {

    private final OrderChatService chatService;
    private final SecurityUtils securityUtils;

    @GetMapping
    @PreAuthorize("hasAnyRole('CUSTOMER','BRIGADE','ADMIN')")
    @Operation(summary = "Conversation summary: availability, unread count, counterpart")
    public ResponseEntity<ApiResponse<OrderChatSummaryDto>> summary(@PathVariable UUID orderId) {
        return ResponseEntity.ok(ApiResponse.success(
                chatService.getSummary(orderId, securityUtils.getCurrentUserId(), securityUtils.getCurrentUserRole())));
    }

    @GetMapping("/messages")
    @PreAuthorize("hasAnyRole('CUSTOMER','BRIGADE','ADMIN')")
    @Operation(summary = "Messages, ascending; cursor by message id: before (older) or after (newer)")
    public ResponseEntity<ApiResponse<OrderMessagesPageDto>> messages(
            @PathVariable UUID orderId,
            @RequestParam(value = "before", required = false) UUID before,
            @RequestParam(value = "after", required = false) UUID after,
            @RequestParam(value = "size", required = false) Integer size) {
        return ResponseEntity.ok(ApiResponse.success(chatService.getMessages(
                orderId, securityUtils.getCurrentUserId(), securityUtils.getCurrentUserRole(), before, after, size)));
    }

    @PostMapping(value = "/messages", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('CUSTOMER','BRIGADE')")
    @Idempotent
    @Operation(summary = "Send a message: text and/or up to 5 photos (JPEG, PNG, WebP, up to 10 MB each)")
    public ResponseEntity<ApiResponse<OrderMessageDto>> send(
            @PathVariable UUID orderId,
            @RequestParam(value = "text", required = false) String text,
            @RequestParam(value = "files", required = false) List<MultipartFile> files) {
        OrderMessageDto dto = chatService.send(
                orderId, securityUtils.getCurrentUserId(), securityUtils.getCurrentUserRole(), text, files);
        return ResponseEntity.ok(ApiResponse.success(dto));
    }

    @PostMapping("/read")
    @PreAuthorize("hasAnyRole('CUSTOMER','BRIGADE','ADMIN')")
    @Operation(summary = "Mark the conversation as read (no effect for admin)")
    public ResponseEntity<ApiResponse<Void>> read(@PathVariable UUID orderId) {
        chatService.markRead(orderId, securityUtils.getCurrentUserId(), securityUtils.getCurrentUserRole());
        return ResponseEntity.ok(ApiResponse.success(null));
    }
}
