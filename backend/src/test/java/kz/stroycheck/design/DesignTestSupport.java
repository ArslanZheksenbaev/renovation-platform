package kz.stroycheck.design;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import kz.stroycheck.design.config.DesignProperties;

/** Shared fixtures of the design unit tests. */
public final class DesignTestSupport {

    private DesignTestSupport() {}

    /** Defaults of the TZ, but with no real pauses: the tests must be fast. */
    public static DesignProperties properties() {
        DesignProperties properties = new DesignProperties();
        properties.setProviderRetryPauses(List.of(Duration.ZERO, Duration.ZERO));
        properties.getStub().setDelay(Duration.ZERO);
        properties.getBfl().setApiKey("test-bfl-key");
        properties.getBfl().setPollInterval(Duration.ZERO);
        properties.getBfl().setBaseUrl("https://bfl.test");
        properties.getGemini().setApiKey("test-gemini-key");
        properties.getGemini().setBaseUrl("https://gemini.test");
        return properties;
    }

    public static Clock clockAt(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
    }
}
