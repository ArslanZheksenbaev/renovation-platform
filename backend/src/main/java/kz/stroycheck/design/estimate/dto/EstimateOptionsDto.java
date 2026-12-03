package kz.stroycheck.design.estimate.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** Values of the estimate form (TZ-10, p. 5.1). */
public record EstimateOptionsDto(
        List<String> cities,
        String defaultCity,
        List<OptionDto> tiers,
        List<OptionDto> roomConditions,
        OffsetDateTime pricesCollectedAt,
        List<String> priceShops,
        BigDecimal reservePct,
        BigDecimal accuracyPct) {

    public record OptionDto(String code, String name, String hint) {}
}
