package kz.stroycheck.kafka.event;

import java.util.UUID;

/** Published after contract is saved with GENERATING status. */
public record ContractGenerationEvent(UUID contractId) {}
