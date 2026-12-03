package kz.stroycheck.design.estimate.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Parameters of the estimate in the request (TZ-10, p. 5.3): all fields are optional. A missing field keeps the
 * value of the saved estimate, or the default if there is none. Enums arrive as strings: a wrong one is
 * ESTIMATE_002, not a generic parse error.
 */
public record EstimateParamsRequest(
        String tier,
        String city,
        String roomCondition,
        Integer doors,
        Integer windows,
        BigDecimal apronLengthM,
        List<String> excludedCategories,
        Boolean includeWorks,
        Boolean includeReserve) {}
