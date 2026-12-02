package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.io.Serializable;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.*;

/**
 * Moment up to which a participant has read the conversation of an order.
 */
@Entity
@Table(name = "order_chat_reads")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OrderChatRead {

    @EmbeddedId
    private Key id;

    @Column(name = "last_read_at", nullable = false)
    private OffsetDateTime lastReadAt;

    @Embeddable
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {

        @Column(name = "order_id", nullable = false)
        private UUID orderId;

        @Column(name = "user_id", nullable = false)
        private UUID userId;
    }
}
