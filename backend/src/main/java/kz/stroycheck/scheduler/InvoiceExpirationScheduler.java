package kz.stroycheck.scheduler;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import kz.stroycheck.annotation.ConditionalOnEscrowMode;
import kz.stroycheck.entity.InvoiceRequest;
import kz.stroycheck.entity.InvoiceStatus;
import kz.stroycheck.repository.InvoiceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Expires unpaid Kaspi invoices. Part of the ESCROW flow, disabled in DIRECT mode.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnEscrowMode
public class InvoiceExpirationScheduler {

    private final InvoiceRepository invoiceRepository;
    private final StringRedisTemplate stringRedisTemplate;

    /**
     * Runs every hour to expire unpaid Kaspi Invoices.
     * Uses batched pagination to avoid OOM with large datasets.
     */
    @Scheduled(fixedRateString = "${app.scheduling.expire-invoice-rate:3600000}")
    public void processExpiredInvoices() {
        String lockKey = "lock:scheduler:expire-invoices";
        Boolean acquired = stringRedisTemplate.opsForValue().setIfAbsent(lockKey, "locked", Duration.ofMinutes(10));
        if (acquired == null || !acquired) {
            log.debug("Invoice expiration scheduler lock already held by another instance. Skipping.");
            return;
        }

        try {
            log.info("Running invoice expiration scheduler...");

            int batchSize = 500;
            int totalExpired = 0;
            List<InvoiceRequest> batch;

            do {
                batch = invoiceRepository.findByStatusAndExpiresAtBefore(
                        InvoiceStatus.PENDING,
                        OffsetDateTime.now(),
                        org.springframework.data.domain.PageRequest.of(0, batchSize));

                for (InvoiceRequest invoice : batch) {
                    try {
                        invoice.setStatus(InvoiceStatus.EXPIRED);
                        invoiceRepository.save(invoice);
                        totalExpired++;
                        log.info("Invoice {} expired", invoice.getKaspiInvoiceId());
                    } catch (Exception e) {
                        log.error("Failed to expire invoice id={}", invoice.getId(), e);
                    }
                }
            } while (!batch.isEmpty() && totalExpired < 50_000); // safety limit

            if (totalExpired > 0) {
                log.info("Invoice expiration completed: {} invoices expired", totalExpired);
            }
        } finally {
            stringRedisTemplate.delete(lockKey);
        }
    }
}
