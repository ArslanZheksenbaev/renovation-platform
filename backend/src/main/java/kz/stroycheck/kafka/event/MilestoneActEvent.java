package kz.stroycheck.kafka.event;

import java.util.UUID;

/** Published when a milestone becomes CONFIRMED: its act is generated asynchronously (TZ-3, p. 6.1). */
public record MilestoneActEvent(UUID milestoneId) {}
