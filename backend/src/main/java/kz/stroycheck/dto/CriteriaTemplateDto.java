package kz.stroycheck.dto;

import java.util.List;

/**
 * Ready-made acceptance criteria for typical works.
 */
public record CriteriaTemplateDto(String code, String title, List<CriterionRequest> criteria) {}
