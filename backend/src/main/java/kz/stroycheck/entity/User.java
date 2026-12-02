package kz.stroycheck.entity;

import jakarta.persistence.*;
import lombok.*;

/**
 * Platform user entity — represents customers, brigades, and admins.
 * <p>
 * Passwords are stored as bcrypt hashes. IIN (Individual Identification Number)
 * is used for identity verification in Kazakhstan.
 * </p>
 */
@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User extends BaseEntity {

    @Column(name = "email", unique = true, nullable = false, length = 255)
    private String email;

    @Column(name = "phone", unique = true, nullable = false, length = 20)
    private String phone;

    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false)
    private UserRole role;

    @Column(name = "full_name", nullable = false, length = 255)
    private String fullName;

    @Column(name = "city", length = 100)
    private String city;

    @Column(name = "iin", length = 12)
    private String iin;

    @Column(name = "avatar_url")
    private String avatarUrl;

    @Builder.Default
    @Column(name = "is_active")
    private Boolean isActive = true;

    @Builder.Default
    @Column(name = "is_email_verified")
    private Boolean isEmailVerified = false;

    /** When the phone was confirmed by an SMS code (TZ-6); null means not confirmed. */
    @Column(name = "phone_verified_at")
    private java.time.OffsetDateTime phoneVerifiedAt;
}
