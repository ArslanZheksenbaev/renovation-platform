package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import lombok.*;

/**
 * Link between a user and an account of an external sign-in provider (TZ-5).
 * <p>
 * {@code subject} is the stable account id of the provider ({@code sub} of the Google ID token),
 * {@code email} is the provider's email at the last sign-in (shown in the profile only).
 * </p>
 */
@Entity
@Table(name = "user_identities")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserIdentity extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 20)
    private IdentityProvider provider;

    @Column(name = "subject", nullable = false, length = 255)
    private String subject;

    @Column(name = "email", nullable = false, length = 255)
    private String email;

    @Column(name = "linked_at", nullable = false)
    private OffsetDateTime linkedAt;

    @Column(name = "last_login_at")
    private OffsetDateTime lastLoginAt;
}
