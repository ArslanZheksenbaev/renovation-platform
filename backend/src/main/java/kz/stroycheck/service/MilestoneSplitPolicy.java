package kz.stroycheck.service;

import java.util.List;
import kz.stroycheck.config.MilestoneSplitProperties;
import kz.stroycheck.dto.SplitPolicyDto;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Checks that the order amount is not split between milestones too unevenly (soft insurance limits from
 * {@link MilestoneSplitProperties}). Used both when the customer creates milestones and when the brigade proposes
 * another split, so neither party can push the other into an abusive split.
 */
@Component
@RequiredArgsConstructor
public class MilestoneSplitPolicy {

    private final MilestoneSplitProperties properties;

    /**
     * @param titles  milestone titles in milestone order (used in error messages)
     * @param amounts milestone amounts in the same order; their sum is checked separately by the caller
     * @param total   order amount
     * @throws BusinessException {@link ErrorCode#MILESTONE_SPLIT_UNBALANCED} with the first violated limit
     */
    public void validate(List<String> titles, List<Long> amounts, long total) {
        int n = amounts.size();
        if (!properties.isEnabled() || n < 2 || total <= 0) {
            return;
        }

        int max = properties.getMaxSharePercent();
        int min = properties.getMinSharePercent();
        // Several minimal milestones must fit into 100% — otherwise the min limit is impossible to meet
        boolean checkMin = min > 0 && (long) min * n <= 100;

        for (int i = 0; i < n; i++) {
            long amount = amounts.get(i);
            if (exceeds(amount, total, max)) {
                throw unbalanced(String.format(
                        "Milestone \"%s\" is %s%% of the order amount, one milestone can be at most %d%%",
                        titles.get(i), share(amount, total), max));
            }
            if (checkMin && below(amount, total, min)) {
                throw unbalanced(String.format(
                        "Milestone \"%s\" is %s%% of the order amount, every milestone must be at least %d%%",
                        titles.get(i), share(amount, total), min));
            }
        }

        if (n >= properties.getLastShareFromMilestones()) {
            long last = amounts.get(n - 1);
            int maxLast = properties.getMaxLastSharePercent();
            if (exceeds(last, total, maxLast)) {
                throw unbalanced(String.format(
                        "The last milestone \"%s\" is %s%% of the order amount, it can be at most %d%%",
                        titles.get(n - 1), share(last, total), maxLast));
            }
        }
    }

    /**
     * Current limits, so the client can validate the split before sending it. The order-responses flags are
     * not known here: {@code MilestoneSplitController} fills them in.
     */
    public SplitPolicyDto describe() {
        return new SplitPolicyDto(
                properties.isEnabled(),
                properties.getMaxSharePercent(),
                properties.getMaxLastSharePercent(),
                properties.getLastShareFromMilestones(),
                properties.getMinSharePercent(),
                false,
                0);
    }

    private static boolean exceeds(long amount, long total, int percent) {
        return amount * 100 > total * percent;
    }

    private static boolean below(long amount, long total, int percent) {
        return amount * 100 < total * percent;
    }

    private static String share(long amount, long total) {
        return String.format(java.util.Locale.ROOT, "%.1f", amount * 100.0 / total);
    }

    private static BusinessException unbalanced(String message) {
        return new BusinessException(ErrorCode.MILESTONE_SPLIT_UNBALANCED, message);
    }
}
