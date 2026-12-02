package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.CriteriaTemplateDto;
import kz.stroycheck.service.CriteriaService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ready-made acceptance criteria for typical works (screed, tiles, electrics).
 */
@RestController
@RequestMapping("/api/v1/criteria-templates")
@RequiredArgsConstructor
@Tag(name = "Milestones", description = "Order milestones management")
public class CriteriaTemplateController {

    private final CriteriaService criteriaService;

    @GetMapping
    @Operation(summary = "Acceptance criteria templates")
    public ResponseEntity<ApiResponse<List<CriteriaTemplateDto>>> getTemplates() {
        return ResponseEntity.ok(ApiResponse.success(criteriaService.getTemplates()));
    }
}
