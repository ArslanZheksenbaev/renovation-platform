package kz.stroycheck.kafka.event;

import java.util.UUID;

/** Published after invoice is saved with CREATING status. */
public record KaspiInvoiceEvent(UUID invoiceId) {}
