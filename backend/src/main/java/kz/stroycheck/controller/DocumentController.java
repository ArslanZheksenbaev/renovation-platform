package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.MilestoneActDto;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.DocumentPackageService;
import kz.stroycheck.service.MilestoneActService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Acts of completed work and the document package of an order (TZ-3, sections 6-7). */
@RestController
@RequestMapping("/api/v1/orders/{orderId}")
@RequiredArgsConstructor
@Tag(name = "Documents", description = "Milestone acts and the document package (ZIP)")
public class DocumentController {

    private final MilestoneActService actService;
    private final DocumentPackageService packageService;
    private final SecurityUtils securityUtils;

    @GetMapping("/documents/acts")
    @Operation(summary = "Acts of the order's accepted milestones")
    public ResponseEntity<ApiResponse<List<MilestoneActDto>>> listActs(@PathVariable UUID orderId) {
        UUID userId = securityUtils.getCurrentUserId();
        return ResponseEntity.ok(ApiResponse.success(actService.listForOrder(orderId, userId)));
    }

    @GetMapping("/documents/acts/{milestoneId}/pdf")
    @Operation(summary = "Download link of a milestone act (202 while it is being generated)")
    public ResponseEntity<ApiResponse<PdfUrlResponse>> getActPdf(
            @PathVariable UUID orderId, @PathVariable UUID milestoneId) {
        UUID userId = securityUtils.getCurrentUserId();
        return ResponseEntity.ok(
                ApiResponse.success(new PdfUrlResponse(actService.getPdfUrl(orderId, milestoneId, userId))));
    }

    /**
     * ZIP with the signed contract, acts, receipts, journal, photos and a SHA-256 manifest. Checks run before the
     * response starts, so errors are returned as regular JSON; then the archive is streamed.
     */
    @GetMapping("/documents.zip") // no "produces": errors before streaming must still render as JSON
    @Operation(summary = "Document package of the order (parties and admin, 5 downloads per hour)")
    public void downloadPackage(@PathVariable UUID orderId, HttpServletResponse response) throws IOException {
        UUID userId = securityUtils.getCurrentUserId();
        DocumentPackageService.DocumentPackage pkg = packageService.prepare(orderId, userId);

        response.setContentType("application/zip");
        response.setHeader(
                "Content-Disposition",
                "attachment; filename=\"" + asciiName(pkg.fileName()) + "\"; filename*=UTF-8''"
                        + URLEncoder.encode(pkg.fileName(), StandardCharsets.UTF_8)
                                .replace("+", "%20"));
        response.setHeader("Cache-Control", "no-store");
        packageService.write(pkg, response.getOutputStream());
    }

    private static String asciiName(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    record PdfUrlResponse(String pdfUrl) {}
}
