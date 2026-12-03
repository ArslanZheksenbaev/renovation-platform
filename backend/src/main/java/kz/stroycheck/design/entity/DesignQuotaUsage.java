package kz.stroycheck.design.entity;

import jakarta.persistence.*;
import java.io.Serializable;
import java.util.UUID;
import lombok.*;

/**
 * Used generations of a user in a quota period ({@code FREE:2026-11} or {@code PRO:{subscriptionId}}).
 * Changed only by the atomic native queries of the repository.
 */
@Entity
@Table(name = "design_quota_usage")
@IdClass(DesignQuotaUsage.Key.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class DesignQuotaUsage {

    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Id
    @Column(name = "period_key", nullable = false, updatable = false, length = 64)
    private String periodKey;

    @Column(name = "used", nullable = false)
    private int used;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {
        private UUID userId;
        private String periodKey;
    }
}
