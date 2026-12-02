package kz.stroycheck.scheduler;

import java.time.Clock;
import java.time.OffsetDateTime;
import kz.stroycheck.config.PaymentProperties;
import kz.stroycheck.entity.StagePaymentStatus;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.service.StagePaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Payment reminders: to the customer when a payment stays DUE too long, to the brigade when it does not answer
 * a MARKED_PAID payment. Not more often than {@code reminders.repeat-interval} per payment.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentReminderScheduler {

    static final String LOCK_KEY = "lock:scheduler:payment-reminders";

    private final StagePaymentRepository paymentRepository;
    private final StagePaymentService paymentService;
    private final PaymentProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final Clock clock;

    @Scheduled(fixedRateString = "${stroycheck.payments.reminders.rate:3600000}")
    public void run() {
        PaymentBatchRunner.withLock(redisTemplate, LOCK_KEY, () -> {
            remind(StagePaymentStatus.DUE);
            remind(StagePaymentStatus.MARKED_PAID);
        });
    }

    int remind(StagePaymentStatus status) {
        PaymentProperties.Reminders cfg = properties.getReminders();
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime since =
                now.minus(status == StagePaymentStatus.DUE ? cfg.getDueReminderAfter() : cfg.getConfirmReminderAfter());
        OffsetDateTime remindedBefore = now.minus(cfg.getRepeatInterval());
        return PaymentBatchRunner.process(
                "payment-reminder-" + status,
                page -> paymentRepository.findIdsToRemind(status, since, remindedBefore, page),
                paymentService::remind);
    }
}
