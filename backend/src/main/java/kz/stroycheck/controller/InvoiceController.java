package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import kz.stroycheck.annotation.ConditionalOnEscrowMode;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.InvoiceDto;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.InvoiceService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for Kaspi Invoices.
 */
@RestController
@RequestMapping("/api/v1/invoices")
@RequiredArgsConstructor
@Tag(name = "Invoices", description = "Issuing Kaspi Invoices")
@ConditionalOnEscrowMode
public class InvoiceController {

    private final InvoiceService invoiceService;
    private final SecurityUtils securityUtils;

    @PostMapping("/milestone/{milestoneId}")
    @PreAuthorize("hasRole('BRIGADE')")
    @Operation(summary = "Brigade issues Kaspi Invoice for a confirmed milestone")
    public ResponseEntity<ApiResponse<InvoiceDto>> createInvoice(@PathVariable UUID milestoneId) {
        InvoiceDto invoice = invoiceService.createInvoice(milestoneId, securityUtils.getCurrentUserId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(invoice, "Kaspi Invoice issued to customer"));
    }

    @GetMapping("/milestone/{milestoneId}")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'BRIGADE')")
    @Operation(summary = "Get invoice by milestone ID")
    public ResponseEntity<ApiResponse<InvoiceDto>> getInvoiceByMilestone(@PathVariable UUID milestoneId) {
        InvoiceDto invoice = invoiceService.getInvoiceByMilestone(milestoneId, securityUtils.getCurrentUserId());
        return ResponseEntity.ok(ApiResponse.success(invoice));
    }
}
