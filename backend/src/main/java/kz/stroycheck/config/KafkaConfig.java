package kz.stroycheck.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class KafkaConfig {

    public static final String KASPI_WEBHOOKS_TOPIC = "kaspi-webhooks";
    public static final String CONTRACT_GENERATION_TOPIC = "contract-generation";
    public static final String CONTRACT_PDF_TOPIC = "contract-pdf-generation";
    public static final String KASPI_INVOICE_TOPIC = "kaspi-invoice-creation";
    public static final String PUSH_NOTIFICATIONS_TOPIC = "push-notifications";
    public static final String PAYMENT_EVENTS_TOPIC = "payment-events";
    public static final String MILESTONE_ACT_TOPIC = "milestone-act-generation";
    public static final String DESIGN_GENERATION_TOPIC = "design-generation";

    @Bean
    public NewTopic pushNotificationsTopic() {
        return TopicBuilder.name(PUSH_NOTIFICATIONS_TOPIC)
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic paymentEventsTopic() {
        return TopicBuilder.name(PAYMENT_EVENTS_TOPIC).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic contractGenerationTopic() {
        return TopicBuilder.name(CONTRACT_GENERATION_TOPIC)
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic milestoneActTopic() {
        return TopicBuilder.name(MILESTONE_ACT_TOPIC).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic contractPdfTopic() {
        return TopicBuilder.name(CONTRACT_PDF_TOPIC).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic designGenerationTopic() {
        return TopicBuilder.name(DESIGN_GENERATION_TOPIC)
                .partitions(3)
                .replicas(1)
                .build();
    }

    /**
     * Global Kafka error handler:
     * - Retry up to 3 times with 2-second intervals
     * - After 3 failures → send to DLT (Dead Letter Topic)
     * - Fatal exceptions (deserialization, class cast) → DLT immediately, no retry
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        var recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate);
        var backOff = new FixedBackOff(2000L, 3); // 3 retries, 2s interval
        return new DefaultErrorHandler(recoverer, backOff);
    }
}
