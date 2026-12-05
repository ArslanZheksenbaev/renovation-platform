package kz.stroycheck.config;

import jakarta.validation.constraints.Min;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

/**
 * Publication of orders and brigade responses ({@code stroycheck.responses.*}, TZ-4).
 */
@Getter
@Setter
@Validated
@Configuration
@ConfigurationProperties(prefix = "stroycheck.responses")
public class ResponsesProperties {

    /** Switches publication, the feed and responses off; the catalog and direct assignment keep working. */
    private boolean enabled = true;

    /** How long a published order stays in the feed, days. */
    @Min(1)
    private int publicationDays = 14;

    /** Active (PENDING) responses per order. */
    @Min(1)
    private int maxPerOrder = 15;

    /** Active (PENDING) responses of one brigade at the same time. */
    @Min(1)
    private int maxActivePerBrigade = 20;

    /** "New order" notifications to one brigade per day. */
    @Min(0)
    private int feedNotificationsPerDay = 10;

    /** @throws ResourceNotFoundException (404) when order responses are switched off */
    public void requireEnabled() {
        if (!enabled) {
            throw new ResourceNotFoundException(ErrorCode.GENERAL_NOT_FOUND);
        }
    }
}
