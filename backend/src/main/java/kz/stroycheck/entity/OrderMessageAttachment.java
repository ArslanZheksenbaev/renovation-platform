package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.*;

/**
 * Photo attached to an order message. The object lives in the media bucket; only presigned links go out.
 */
@Entity
@Table(name = "order_message_attachments")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OrderMessageAttachment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "message_id", nullable = false)
    private OrderMessage message;

    @Column(name = "object_key", nullable = false, length = 512)
    private String objectKey;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private Long sizeBytes;

    @Column(name = "original_name")
    private String originalName;

    @Column(name = "position", nullable = false)
    private Short position;
}
