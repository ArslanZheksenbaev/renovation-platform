package kz.stroycheck.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ParsedMilestoneDto(
        String title,
        String description,
        Long amount,
        BigDecimal percentOfTotal,
        Integer sortOrder,
        LocalDate dueDate) {}
