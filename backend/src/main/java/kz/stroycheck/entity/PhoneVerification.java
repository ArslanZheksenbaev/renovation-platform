package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import lombok.*;

/**
 * Phone confirmation / change attempt (TZ-6). Doubles as the journal of changes: a row with
 * {@code purpose = CHANGE} and a {@code verifiedAt} is a completed change.
 */
@Entity
@Table(name = "phone_verifications")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PhoneVerification extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 10)
    private PhoneVerificationPurpose purpose;

    /** The number the SMS code was sent to (the new number for CHANGE). */
    @Column(name = "phone", nullable = false, length = 20)
    private String phone;

    /** For CHANGE: the number before the change. */
    @Column(name = "old_phone", length = 20)
    private String oldPhone;

    @Column(name = "code_hash", nullable = false, length = 255)
    private String codeHash;

    /** For CHANGE of an account without a password: hash of the code sent to the account email. */
    @Column(name = "email_code_hash", length = 255)
    private String emailCodeHash;

    @Builder.Default
    @Column(name = "attempts", nullable = false)
    private int attempts = 0;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "verified_at")
    private OffsetDateTime verifiedAt;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "user_agent", length = 500)
    private String userAgent;

    public boolean isExpiredAt(OffsetDateTime now) {
        return !now.isBefore(expiresAt);
    }

    public boolean isMaxAttemptsExceeded() {
        return attempts >= maxAttempts;
    }
}
