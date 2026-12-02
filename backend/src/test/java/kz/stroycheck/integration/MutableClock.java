package kz.stroycheck.integration;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * Test clock that can be moved forward, so time-based rules (auto-confirmation after 7 days) can be tested
 * without waiting.
 */
public class MutableClock extends Clock {

    private volatile Instant instant;
    private final ZoneId zone;

    public MutableClock(Instant instant, ZoneId zone) {
        this.instant = instant.truncatedTo(ChronoUnit.MILLIS);
        this.zone = zone;
    }

    public void advance(Duration duration) {
        instant = instant.plus(duration);
    }

    /**
     * Back to "now", truncated to milliseconds: PostgreSQL stores microseconds, so a sub-microsecond Windows
     * timestamp could be rounded up and appear later than "now" in boundary checks.
     */
    public void reset() {
        instant = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return new MutableClock(instant, zone);
    }

    @Override
    public Instant instant() {
        return instant;
    }
}
