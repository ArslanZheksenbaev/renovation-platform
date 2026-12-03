package kz.stroycheck.design.estimate.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

/** Estimate configuration ({@code stroycheck.design.estimate.*}, TZ-10, p. 8). */
@Getter
@Setter
@Validated
@Configuration
@ConfigurationProperties(prefix = EstimateProperties.PREFIX)
public class EstimateProperties {

    public static final String PREFIX = "stroycheck.design.estimate";

    /** Reserve for the unforeseen, percent of materials and works. */
    @NotNull
    @DecimalMin("0")
    private BigDecimal reservePct = BigDecimal.TEN;

    /** Accuracy of the range around the total, percent. */
    @NotNull
    @DecimalMin("0")
    private BigDecimal accuracyPct = BigDecimal.valueOf(15);

    /** City of the estimate when the user has none (or it is not in the region table). */
    @NotBlank
    private String defaultCity = "Алматы";

    @Valid
    private Opening door = new Opening(BigDecimal.valueOf(0.8), BigDecimal.valueOf(2.0));

    @Valid
    private Opening window = new Opening(BigDecimal.valueOf(1.5), BigDecimal.valueOf(1.5));

    /** Height of the kitchen apron, m. */
    @NotNull
    @DecimalMin("0")
    private BigDecimal apronHeightM = BigDecimal.valueOf(0.6);

    @Valid
    private RateLimit rateLimit = new RateLimit();

    @Valid
    private Parser parser = new Parser();

    @Getter
    @Setter
    public static class Opening {
        @NotNull
        private BigDecimal widthM;

        @NotNull
        private BigDecimal heightM;

        public Opening() {}

        public Opening(BigDecimal widthM, BigDecimal heightM) {
            this.widthM = widthM;
            this.heightM = heightM;
        }
    }

    @Getter
    @Setter
    public static class RateLimit {
        @Min(1)
        private int max = 60;

        @NotNull
        private Duration window = Duration.ofHours(1);
    }

    @Getter
    @Setter
    public static class Parser {
        /** A category with fewer sources is not applied on import. */
        @Min(1)
        private int minSources = 2;

        /** A parser price older than this falls back to the manual price. */
        @NotNull
        private Duration maxAge = Duration.ofDays(90);

        /** An import changes a price by more than this percent: a warning. */
        @NotNull
        private BigDecimal reviewChangePct = BigDecimal.valueOf(40);
    }
}
