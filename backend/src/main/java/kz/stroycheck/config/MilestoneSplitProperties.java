package kz.stroycheck.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

/**
 * Limits on how the order amount is split between milestones ({@code stroycheck.milestones.split.*}).
 * <p>
 * Protects the brigade from a split where the main work is paid with pennies and almost everything is
 * deferred to the last milestone (and the customer from paying almost everything up front). The defaults are
 * deliberately soft: they only cut off obvious abuse. An order with a single milestone is never checked.
 * </p>
 */
@Getter
@Setter
@Validated
@Configuration
@ConfigurationProperties(prefix = "stroycheck.milestones.split")
public class MilestoneSplitProperties {

    private boolean enabled = true;

    /** One milestone may be at most this share of the order amount, %. */
    @Min(1)
    @Max(100)
    private int maxSharePercent = 60;

    /** The last milestone may be at most this share, %. Applies from {@link #lastShareFromMilestones} milestones. */
    @Min(1)
    @Max(100)
    private int maxLastSharePercent = 40;

    /**
     * The last-milestone limit applies only to orders with at least this many milestones: with two milestones
     * it would contradict {@link #maxSharePercent} (60/40 would be the only valid split).
     */
    @Min(2)
    private int lastShareFromMilestones = 3;

    /** Every milestone must be at least this share, %. */
    @Min(0)
    @Max(50)
    private int minSharePercent = 3;

    @AssertTrue(message = "stroycheck.milestones.split.max-last-share-percent must not exceed max-share-percent")
    public boolean isLastShareValid() {
        return maxLastSharePercent <= maxSharePercent;
    }

    @AssertTrue(message = "stroycheck.milestones.split.min-share-percent must be less than max-last-share-percent")
    public boolean isMinShareValid() {
        return minSharePercent < maxLastSharePercent;
    }
}
