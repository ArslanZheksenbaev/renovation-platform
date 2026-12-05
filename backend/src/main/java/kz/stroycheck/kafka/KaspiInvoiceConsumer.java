package kz.stroycheck.kafka;

import java.util.UUID;
import kz.stroycheck.annotation.ConditionalOnEscrowMode;
import kz.stroycheck.config.KafkaConfig;
import kz.stroycheck.entity.InvoiceRequest;
import kz.stroycheck.entity.InvoiceStatus;
import kz.stroycheck.repository.InvoiceRepository;
import kz.stroycheck.service.KaspiInvoiceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnEscrowMode
public class KaspiInvoiceConsumer {

    private final InvoiceRepository invoiceRepository;
    private final KaspiInvoiceService kaspiInvoiceService;
    private final TransactionTemplate transactionTemplate;

    @KafkaListener(topics = KafkaConfig.KASPI_INVOICE_TOPIC, groupId = "stroycheck-group")
    public void consume(String message) {
        UUID invoiceId = UUID.fromString(message);

        InvoiceRequest invoice = transactionTemplate.execute(status -> {
            InvoiceRequest inv = invoiceRepository.findById(invoiceId).orElse(null);
            if (inv == null) {
                log.error("Invoice {} not found", invoiceId);
                return null;
            }
            if (inv.getStatus() != InvoiceStatus.CREATING) {
                log.info("Invoice {} not in CREATING state ({}), skipping", invoiceId, inv.getStatus());
                return null;
            }
            return inv;
        });

        if (invoice == null) {
            return;
        }

        try {
            String kaspiId = kaspiInvoiceService.createKaspiInvoice(invoice);
            finalizeInvoice(invoiceId, kaspiId);
            log.info("Invoice {} finalized with kaspiId={}", invoiceId, kaspiId);
        } catch (Exception e) {
            if (isTransientError(e)) {
                log.warn("Transient error creating Kaspi invoice {}, rethrowing for retry", invoiceId, e);
                throw new RuntimeException("Transient: " + e.getMessage(), e);
            } else {
                log.error("Fatal error creating Kaspi invoice {}: {}", invoiceId, e.getMessage(), e);
                markInvoiceFailed(invoiceId);
            }
        }
    }

    private void finalizeInvoice(UUID invoiceId, String kaspiId) {
        transactionTemplate.executeWithoutResult(
                status -> invoiceRepository.findById(invoiceId).ifPresent(inv -> {
                    inv.setKaspiInvoiceId(kaspiId);
                    inv.setStatus(InvoiceStatus.PENDING);
                    invoiceRepository.save(inv);
                }));
    }

    private void markInvoiceFailed(UUID invoiceId) {
        transactionTemplate.executeWithoutResult(
                status -> invoiceRepository.findById(invoiceId).ifPresent(inv -> {
                    inv.setStatus(InvoiceStatus.CREATION_FAILED);
                    invoiceRepository.save(inv);
                }));
    }

    private boolean isTransientError(Exception e) {
        String msg = e.getMessage() != null ? e.getMessage().toLowerCase() : "";
        return msg.contains("timeout")
                || msg.contains("connection")
                || msg.contains("502")
                || msg.contains("503")
                || msg.contains("504")
                || e instanceof java.net.SocketTimeoutException
                || e instanceof java.net.ConnectException;
    }
}
