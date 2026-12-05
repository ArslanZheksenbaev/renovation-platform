package kz.stroycheck.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

/**
 * Stage payment configuration ({@code stroycheck.payments.*}).
 * <p>
 * In {@link PaymentMode#DIRECT} mode the customer pays the brigade directly and the platform only
 * records the payment facts. Kaspi invoice / webhook beans are loaded only in {@link PaymentMode#ESCROW}.
 * </p>
 */
@Getter
@Setter
@Validated
@Configuration
@ConfigurationProperties(prefix = "stroycheck.payments")
public class PaymentProperties {

    public static final String MODE_PROPERTY = "stroycheck.payments.mode";

    @NotNull
    private PaymentMode mode = PaymentMode.DIRECT;

    @Valid
    private Reminders reminders = new Reminders();

    @Valid
    private AutoConfirm autoConfirm = new AutoConfirm();

    @Getter
    @Setter
    public static class Reminders {
        /** Scheduler period, ms. */
        private long rate = 3_600_000L;
        /** Remind the customer when a payment stays DUE longer than this. */
        @NotNull
        private Duration dueReminderAfter = Duration.ofDays(3);
        /** Remind the brigade when a payment stays MARKED_PAID longer than this. */
        @NotNull
        private Duration confirmReminderAfter = Duration.ofDays(3);
        /** Minimal interval between two reminders for the same payment. */
        @NotNull
        private Duration repeatInterval = Duration.ofDays(1);
    }

    @Getter
    @Setter
    public static class AutoConfirm {
        private boolean enabled = true;
        /** Scheduler period, ms. */
        private long rate = 3_600_000L;
        /** Silence after "Paid" before the payment is auto-confirmed. */
        @NotNull
        private Duration after = Duration.ofDays(7);
        /** How long before auto-confirmation the brigade gets a warning. */
        @NotNull
        private Duration warnBefore = Duration.ofDays(1);
    }

    @AssertTrue(
            message = "stroycheck.payments.auto-confirm.warn-before must be positive and less than auto-confirm.after")
    public boolean isWarnBeforeValid() {
        Duration after = autoConfirm.getAfter();
        Duration warn = autoConfirm.getWarnBefore();
        return after == null || warn == null || (!warn.isNegative() && !warn.isZero() && warn.compareTo(after) < 0);
    }

    @AssertTrue(
            message = "stroycheck.payments.reminders.confirm-reminder-after must be less than"
                    + " auto-confirm.after - auto-confirm.warn-before")
    public boolean isConfirmReminderValid() {
        Duration after = autoConfirm.getAfter();
        Duration warn = autoConfirm.getWarnBefore();
        Duration reminder = reminders.getConfirmReminderAfter();
        if (!autoConfirm.isEnabled() || after == null || warn == null || reminder == null) {
            return true;
        }
        return reminder.compareTo(after.minus(warn)) < 0;
    }
}
