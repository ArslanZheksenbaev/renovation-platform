package kz.stroycheck.design.estimate.dto;

import java.math.BigDecimal;
import java.util.List;
import kz.stroycheck.design.entity.DesignMaterialCategory;
import kz.stroycheck.design.estimate.entity.EstimateTier;
import kz.stroycheck.design.estimate.entity.RoomCondition;

/**
 * Resolved parameters of an estimate (TZ-10, p. 4.8): they go to the calculator and, as they are, to the API.
 *
 * @param apronLengthM kitchen only, null for the other rooms
 */
public record EstimateParams(
        EstimateTier tier,
        String city,
        RoomCondition roomCondition,
        int doors,
        int windows,
        BigDecimal apronLengthM,
        List<DesignMaterialCategory> excludedCategories,
        boolean includeWorks,
        boolean includeReserve) {}
