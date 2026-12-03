package kz.stroycheck.config;

import kz.stroycheck.annotation.ConditionalOnEscrowMode;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Kafka topics used only by the Kaspi invoice / webhook flow (ESCROW mode).
 */
@Configuration
@ConditionalOnEscrowMode
public class EscrowKafkaTopicsConfig {

    @Bean
    public NewTopic kaspiWebhooksTopic() {
        return TopicBuilder.name(KafkaConfig.KASPI_WEBHOOKS_TOPIC)
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic kaspiInvoiceTopic() {
        return TopicBuilder.name(KafkaConfig.KASPI_INVOICE_TOPIC)
                .partitions(3)
                .replicas(1)
                .build();
    }
}
