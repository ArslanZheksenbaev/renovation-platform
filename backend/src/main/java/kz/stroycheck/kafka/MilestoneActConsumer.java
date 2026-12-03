package kz.stroycheck.kafka;

import java.util.UUID;
import kz.stroycheck.config.KafkaConfig;
import kz.stroycheck.service.MilestoneActService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Generates the act of a confirmed milestone. Idempotent: a repeated delivery returns the existing act. */
@Slf4j
@Component
@RequiredArgsConstructor
public class MilestoneActConsumer {

    private final MilestoneActService actService;

    @KafkaListener(topics = KafkaConfig.MILESTONE_ACT_TOPIC, groupId = "stroycheck-group")
    public void consume(String message) {
        UUID milestoneId = UUID.fromString(message.trim());
        try {
            actService.generate(milestoneId);
        } catch (Exception e) {
            log.error("Failed to generate the act for milestone {}. Will retry via Kafka.", milestoneId, e);
            throw new RuntimeException("Act generation failed: " + e.getMessage(), e);
        }
    }
}
