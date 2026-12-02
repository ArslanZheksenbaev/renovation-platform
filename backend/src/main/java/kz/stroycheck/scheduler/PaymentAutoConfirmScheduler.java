package kz.stroycheck.scheduler;

import java.time.Clock;
import java.time.OffsetDateTime;
import kz.stroycheck.config.PaymentProperties;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.service.StagePaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Auto-acceptance of stage payments (TZ-1, p. 5.6).
 * <ol>
 *   <li>Warning: MARKED_PAID payments whose deadline is within {@code warn-before} get a one-time warning to
 *       the brigade.</li>
 *   <li>Auto-confirm: MARKED_PAID → CONFIRMED when {@code now ≥ max(auto_confirm_at,
 *       auto_confirm_warned_at + warn-before)}. No auto-confirmation without a warning.</li>
 * </ol>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentAutoConfirmScheduler {

    static final String LOCK_KEY = "lock:scheduler:payment-auto-confirm";

    private final StagePaymentRepository paymentRepository;
    private final StagePaymentService paymentService;
    private final PaymentProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final Clock clock;

    @Scheduled(fixedRateString = "${stroycheck.payments.auto-confirm.rate:3600000}")
    public void run() {
        if (!properties.getAutoConfirm().isEnabled()) {
            return;
        }
        PaymentBatchRunner.withLock(redisTemplate, LOCK_KEY, () -> {
            sendWarnings();
            autoConfirm();
        });
    }

    int sendWarnings() {
        OffsetDateTime threshold =
                OffsetDateTime.now(clock).plus(properties.getAutoConfirm().getWarnBefore());
        return PaymentBatchRunner.process(
                "payment-auto-confirm-warning",
                page -> paymentRepository.findIdsToWarn(threshold, page),
                paymentService::warnAutoConfirm);
    }

    int autoConfirm() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime warnedBefore = now.minus(properties.getAutoConfirm().getWarnBefore());
        return PaymentBatchRunner.process(
                "payment-auto-confirm",
                page -> paymentRepository.findIdsToAutoConfirm(now, warnedBefore, page),
                paymentService::autoConfirm);
    }
}
