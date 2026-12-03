package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import kz.stroycheck.controller.InvoiceController;
import kz.stroycheck.controller.KaspiWebhookController;
import kz.stroycheck.controller.StagePaymentController;
import kz.stroycheck.kafka.KaspiInvoiceConsumer;
import kz.stroycheck.kafka.KaspiWebhookConsumer;
import kz.stroycheck.scheduler.InvoiceExpirationScheduler;
import kz.stroycheck.scheduler.PaymentAutoConfirmScheduler;
import kz.stroycheck.service.InvoiceService;
import kz.stroycheck.service.KaspiInvoiceService;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/**
 * TZ-1, acceptance criterion 1: in DIRECT mode (default) the application starts without a single Kaspi /
 * escrow bean. See {@link PaymentModeEscrowIT} for ESCROW mode.
 */
class PaymentModeIT extends BaseIntegrationTest {

    static final List<Class<?>> ESCROW_BEANS = List.of(
            KaspiInvoiceService.class,
            InvoiceService.class,
            InvoiceController.class,
            KaspiWebhookController.class,
            KaspiWebhookConsumer.class,
            KaspiInvoiceConsumer.class,
            InvoiceExpirationScheduler.class);

    static List<String> topics(ApplicationContext ctx) {
        return ctx.getBeansOfType(NewTopic.class).values().stream()
                .map(NewTopic::name)
                .toList();
    }

    @Autowired
    private ApplicationContext context;

    @Test
    void directMode_NoKaspiOrEscrowBeans() {
        for (Class<?> type : ESCROW_BEANS) {
            assertEquals(0, context.getBeanNamesForType(type).length, type.getSimpleName() + " must not be loaded");
        }
        assertFalse(topics(context).contains("kaspi-webhooks"));
        assertFalse(topics(context).contains("kaspi-invoice-creation"));
        assertTrue(topics(context).contains("payment-events"));
        assertNotNull(context.getBean(StagePaymentController.class));
        assertNotNull(context.getBean(PaymentAutoConfirmScheduler.class));
    }
}
