package kz.stroycheck.config;

import jakarta.validation.constraints.Min;
import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

/**
 * Phone verification and change settings ({@code stroycheck.phone.*}, TZ-6). Length, TTL and attempts of the SMS
 * code come from {@link SmsConfig}.
 */
@Getter
@Setter
@Validated
@Configuration
@ConfigurationProperties(prefix = "stroycheck.phone")
public class PhoneProperties {

    /** Minimum time between two phone changes while the current phone is confirmed. */
    private Duration changeCooldown = Duration.ofDays(30);

    /** SMS per recipient number per day (protects a stranger's number from SMS bombing). */
    @Min(1)
    private int smsPerPhonePerDay = 5;

    /** Lifetime of the code sent to the account email when the account has no password. */
    private Duration emailCodeTtl = Duration.ofMinutes(15);

    /** Failed identity checks (wrong password) allowed within {@link #reauthWindow}. */
    @Min(1)
    private int reauthMaxFailures = 5;

    private Duration reauthWindow = Duration.ofMinutes(15);
}
