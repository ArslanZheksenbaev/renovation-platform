package kz.stroycheck.design.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

/**
 * Design generation configuration ({@code stroycheck.design.*}, TZ-9, p. 9).
 * API keys come only from the environment and must never be logged.
 */
@Getter
@Setter
@Validated
@Configuration
@ConfigurationProperties(prefix = "stroycheck.design")
public class DesignProperties {

    public static final String PREFIX = "stroycheck.design";

    /** false disables the design API, the worker and the watchdog. */
    private boolean enabled = true;

    /** STUB never calls anything outside (local runs, tests); REAL uses the paid providers. */
    @NotNull
    private ProviderMode providerMode = ProviderMode.STUB;

    @Valid
    private Providers providers = new Providers();

    @Valid
    private Gemini gemini = new Gemini();

    @Valid
    private Bfl bfl = new Bfl();

    @Valid
    private Llm llm = new Llm();

    @Valid
    private Stub stub = new Stub();

    @Valid
    private Plans plans = new Plans();

    @Valid
    private RateLimit rateLimit = new RateLimit();

    @Valid
    private Watchdog watchdog = new Watchdog();

    @Valid
    private Photo photo = new Photo();

    /** Longest user wishes text, characters. */
    @Min(1)
    private int promptMaxLength = 500;

    /** Own retries of the image provider on timeout/5xx: pauses before each retry. */
    @NotNull
    private List<Duration> providerRetryPauses = List.of(Duration.ofSeconds(3), Duration.ofSeconds(10));

    public enum ProviderMode {
        REAL,
        STUB
    }

    @Getter
    @Setter
    public static class Providers {
        /** Provider id for the FREE plan. */
        @NotBlank
        private String free = "gemini";
        /** Provider id for the PRO plan. */
        @NotBlank
        private String pro = "bfl-kontext-pro";
    }

    @Getter
    @Setter
    public static class Gemini {
        private String model = "gemini-3.1-flash-lite-image";
        private String baseUrl = "https://generativelanguage.googleapis.com";
        private String apiKey = "";
        private Duration timeout = Duration.ofSeconds(90);
    }

    @Getter
    @Setter
    public static class Bfl {
        private String model = "flux-kontext-pro";
        private String baseUrl = "https://api.bfl.ai";
        private String apiKey = "";
        private Duration pollInterval = Duration.ofSeconds(1);
        /** Total time of submit + polling + download. */
        private Duration timeout = Duration.ofSeconds(120);
    }

    @Getter
    @Setter
    public static class Llm {
        private String model = "claude-haiku-5-5";
        private String effort = "low";
        private Duration timeout = Duration.ofSeconds(60);
        private int maxRetries = 2;
        private long maxTokens = 4000;
        private String apiKey = "";
    }

    @Getter
    @Setter
    public static class Stub {
        /** Artificial delay of the stub provider so the UI shows PROCESSING. */
        private Duration delay = Duration.ofSeconds(2);
    }

    @Getter
    @Setter
    public static class Plans {
        @Valid
        private Free free = new Free();

        @Valid
        private Pro pro = new Pro();
    }

    @Getter
    @Setter
    public static class Free {
        @Min(1)
        private int generationsPerMonth = 3;

        @Min(1)
        private int maxActive = 1;
    }

    @Getter
    @Setter
    public static class Pro {
        @Min(1)
        private int generationsPerPeriod = 50;

        @Min(1)
        private int periodDays = 30;

        @Min(1)
        private int maxActive = 2;

        private int priceKzt = 2990;
    }

    @Getter
    @Setter
    public static class RateLimit {
        @Min(1)
        private int max = 10;

        @NotNull
        private Duration window = Duration.ofHours(1);
    }

    @Getter
    @Setter
    public static class Watchdog {
        @NotNull
        private Duration processingTimeout = Duration.ofMinutes(5);

        @NotNull
        private Duration queuedTimeout = Duration.ofMinutes(15);

        /** Period of the watchdog, ms. */
        private long rate = 60_000L;
    }

    @Getter
    @Setter
    public static class Photo {
        /** Largest accepted upload, bytes. */
        private long maxBytes = 15L * 1024 * 1024;

        /** The short side must be at least this many pixels. */
        private int minShortSide = 512;

        /** The long side is reduced to this many pixels. */
        private int maxLongSide = 2048;

        /** Protection against decompression bombs: larger images are rejected before decoding. */
        private long maxPixels = 60_000_000L;

        private float jpegQuality = 0.9f;
    }
}
