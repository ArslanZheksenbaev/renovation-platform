package kz.stroycheck.dto;

/**
 * Limits on how the order amount may be split between milestones (see {@code MilestoneSplitProperties}).
 *
 * @param lastShareFromMilestones the last-milestone limit applies to orders with at least this many milestones
 */
public record SplitPolicyDto(
        boolean enabled,
        int maxSharePercent,
        int maxLastSharePercent,
        int lastShareFromMilestones,
        int minSharePercent,
        boolean responsesEnabled,
        int responsesMaxPerOrder) {

    /** The same limits with the feature flags of order responses (TZ-4) filled in. */
    public SplitPolicyDto withResponses(boolean responsesEnabled, int responsesMaxPerOrder) {
        return new SplitPolicyDto(
                enabled,
                maxSharePercent,
                maxLastSharePercent,
                lastShareFromMilestones,
                minSharePercent,
                responsesEnabled,
                responsesMaxPerOrder);
    }
}
