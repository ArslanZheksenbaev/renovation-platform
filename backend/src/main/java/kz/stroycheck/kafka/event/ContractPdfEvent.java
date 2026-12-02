package kz.stroycheck.kafka.event;

import java.util.UUID;

/** Published after contract becomes FULLY_SIGNED. */
public record ContractPdfEvent(UUID contractId) {}
