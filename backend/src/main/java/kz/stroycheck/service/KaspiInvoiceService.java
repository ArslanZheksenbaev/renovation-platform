package kz.stroycheck.service;

import java.util.UUID;
import kz.stroycheck.annotation.ConditionalOnEscrowMode;
import kz.stroycheck.entity.InvoiceRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Stub service simulating Kaspi Business API integration.
 */
@Slf4j
@Service
@ConditionalOnEscrowMode
public class KaspiInvoiceService {

    /**
     * Simulates sending a Kaspi Invoice.
     * In production, this would call Kaspi REST API:
     * POST /b2b/v1/invoices
     */
    public String createKaspiInvoice(InvoiceRequest invoice) {
        log.info(
                "Simulating Kaspi Invoice creation for orderId={}, amount={}",
                invoice.getOrder().getId(),
                invoice.getAmount());

        return "KASPI-INV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
