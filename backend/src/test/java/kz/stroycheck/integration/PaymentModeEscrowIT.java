package kz.stroycheck.integration;

import static org.junit.jupiter.api.Assertions.*;

import kz.stroycheck.controller.StagePaymentController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

/**
 * TZ-1: with {@code stroycheck.payments.mode=ESCROW} the Kaspi invoice / webhook beans are loaded again and the
 * context still starts. Stage payments work in both modes.
 */
@TestPropertySource(properties = "stroycheck.payments.mode=ESCROW")
class PaymentModeEscrowIT extends BaseIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void escrowMode_KaspiBeansAreLoaded() {
        for (Class<?> type : PaymentModeIT.ESCROW_BEANS) {
            assertEquals(1, context.getBeanNamesForType(type).length, type.getSimpleName() + " must be loaded");
        }
        assertTrue(PaymentModeIT.topics(context).contains("kaspi-webhooks"));
        assertTrue(PaymentModeIT.topics(context).contains("kaspi-invoice-creation"));
        assertNotNull(context.getBean(StagePaymentController.class));
    }
}
