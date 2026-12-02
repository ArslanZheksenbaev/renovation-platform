package kz.stroycheck.dto;

import java.util.List;
import kz.stroycheck.entity.Specialization;

/**
 * Request DTO for updating brigade profile.
 */
public record UpdateBrigadeRequest(
        String description,
        Integer experienceYears,
        List<Specialization> specializations,
        List<String> portfolioUrls) {}
