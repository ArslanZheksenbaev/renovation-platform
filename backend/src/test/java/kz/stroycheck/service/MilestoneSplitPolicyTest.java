package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.IntStream;
import kz.stroycheck.config.MilestoneSplitProperties;
import kz.stroycheck.dto.SplitPolicyDto;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MilestoneSplitPolicyTest {

    private MilestoneSplitProperties properties;
    private MilestoneSplitPolicy policy;

    @BeforeEach
    void setUp() {
        properties = new MilestoneSplitProperties(); // defaults: max 60, last 40 (from 3 milestones), min 3
        policy = new MilestoneSplitPolicy(properties);
    }

    private void validate(long... amounts) {
        long total = java.util.Arrays.stream(amounts).sum();
        List<String> titles = IntStream.range(0, amounts.length)
                .mapToObj(i -> "Этап " + (i + 1))
                .toList();
        policy.validate(titles, java.util.Arrays.stream(amounts).boxed().toList(), total);
    }

    private BusinessException rejected(long... amounts) {
        BusinessException ex = assertThrows(BusinessException.class, () -> validate(amounts));
        assertEquals(ErrorCode.MILESTONE_SPLIT_UNBALANCED, ex.getErrorCode());
        return ex;
    }

    @Test
    void typicalRenovationSplitPasses() {
        assertDoesNotThrow(() -> validate(100_000, 400_000, 350_000, 150_000));
    }

    @Test
    void singleMilestoneIsNeverChecked() {
        assertDoesNotThrow(() -> validate(1_000_000));
    }

    @Test
    void mainWorkForPenniesAndAlmostEverythingInTheLastMilestoneIsRejected() {
        BusinessException ex = rejected(50, 50, 900);
        assertTrue(ex.getMessage().contains("Этап 3"), ex.getMessage());
        assertTrue(ex.getMessage().contains("90.0%"), ex.getMessage());
    }

    @Test
    void almostEverythingUpFrontIsRejected() {
        rejected(900, 50, 50);
    }

    @Test
    void exactlyAtTheLimitsPasses() {
        assertDoesNotThrow(() -> validate(600, 30, 370)); // 60% max, 3% min
        assertDoesNotThrow(() -> validate(570, 30, 400)); // last exactly 40%
        rejected(601, 30, 369);
        rejected(570, 29, 401);
    }

    @Test
    void lastMilestoneAboveFortyPercentIsRejectedFromThreeMilestones() {
        BusinessException ex = rejected(300, 250, 450);
        assertTrue(ex.getMessage().contains("last milestone"), ex.getMessage());
        assertDoesNotThrow(() -> validate(350, 250, 400));
    }

    @Test
    void lastMilestoneLimitDoesNotApplyToTwoMilestones() {
        // With two milestones 40% for the last one would contradict 60% for any milestone
        assertDoesNotThrow(() -> validate(400, 600));
        assertDoesNotThrow(() -> validate(600, 400));
        rejected(300, 700);
    }

    @Test
    void tinyMilestoneIsRejected() {
        BusinessException ex = rejected(500, 20, 480);
        assertTrue(ex.getMessage().contains("at least 3%"), ex.getMessage());
        assertDoesNotThrow(() -> validate(570, 30, 400));
    }

    @Test
    void minLimitIsSkippedWhenItCannotBeMetByAllMilestones() {
        properties.setMinSharePercent(10);
        properties.setMaxSharePercent(100);
        properties.setMaxLastSharePercent(100);
        // 11 milestones × 10% > 100%: the min limit is impossible, so it is not applied
        long[] amounts = new long[11];
        java.util.Arrays.fill(amounts, 90);
        amounts[0] = 100;
        assertDoesNotThrow(() -> validate(amounts));
    }

    @Test
    void disabledPolicyAcceptsAnything() {
        properties.setEnabled(false);
        assertDoesNotThrow(() -> validate(10, 10, 980));
    }

    @Test
    void describeReturnsCurrentLimits() {
        assertEquals(new SplitPolicyDto(true, 60, 40, 3, 3, false, 0), policy.describe());
    }

    @Test
    void propertiesRejectInconsistentLimits() {
        properties.setMaxLastSharePercent(70);
        assertTrue(!properties.isLastShareValid());
        properties.setMaxLastSharePercent(40);
        properties.setMinSharePercent(40);
        assertTrue(!properties.isMinShareValid());
    }
}
