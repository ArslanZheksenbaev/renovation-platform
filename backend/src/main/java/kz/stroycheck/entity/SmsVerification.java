package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import lombok.*;

/**
 * SMS verification entity — stores hashed SMS codes for contract signing.
 * <p>
 * Codes are stored as bcrypt hashes. Each code has a TTL and max attempts.
 * Used for dual-party contract signing via SMS OTP.
 * </p>
 */
@Entity
@Table(name = "sms_verifications")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SmsVerification extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "contract_id", nullable = false)
    private Contract contract;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "phone", nullable = false, length = 20)
    private String phone;

    @Column(name = "code_hash", nullable = false, length = 255)
    private String codeHash;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "verified_at")
    private OffsetDateTime verifiedAt;

    /** Contract revision the code was issued for: a code from an older revision is rejected (TZ-3). */
    @Column(name = "contract_revision")
    private Integer contractRevision;

    /** SHA-256 of the PDF the user is signing. */
    @Column(name = "document_sha256", length = 64)
    private String documentSha256;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "user_agent", length = 500)
    private String userAgent;

    @Builder.Default
    @Column(name = "attempts")
    private Integer attempts = 0;

    @Builder.Default
    @Column(name = "max_attempts")
    private Integer maxAttempts = 3;

    /**
     * Check if the verification code has expired.
     */
    public boolean isExpired() {
        return OffsetDateTime.now().isAfter(expiresAt);
    }

    /**
     * Check if max attempts have been exceeded.
     */
    public boolean isMaxAttemptsExceeded() {
        return attempts >= maxAttempts;
    }

    /**
     * Increment the attempt counter.
     */
    public void incrementAttempts() {
        this.attempts++;
    }
}
