package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import kz.stroycheck.entity.InvoiceRequest;
import kz.stroycheck.entity.Order;
import org.junit.jupiter.api.Test;

class KaspiInvoiceServiceTest {

    private final KaspiInvoiceService kaspiInvoiceService = new KaspiInvoiceService();

    @Test
    void createKaspiInvoice_ReturnsMockId() {
        Order o = Order.builder().build();
        o.setId(UUID.randomUUID());
        InvoiceRequest req = InvoiceRequest.builder().order(o).amount(100L).build();

        String result = kaspiInvoiceService.createKaspiInvoice(req);

        assertNotNull(result);
        assertTrue(result.startsWith("KASPI-INV-"));
    }
}
