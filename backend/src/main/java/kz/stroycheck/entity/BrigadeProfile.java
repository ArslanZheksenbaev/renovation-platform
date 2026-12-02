package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.*;

/**
 * Brigade profile entity — extended info for users with BRIGADE role.
 * <p>
 * Contains verification status, specializations, portfolio, ratings,
 * and earnings statistics. Linked 1:1 with a User.
 * </p>
 */
@Entity
@Table(name = "brigade_profiles")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BrigadeProfile extends BaseEntity {

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "experience_years")
    private Integer experienceYears;

    @Column(name = "specializations")
    @Convert(converter = SpecializationArrayConverter.class)
    private List<Specialization> specializations;

    @Column(name = "portfolio_urls")
    @Convert(converter = StringArrayConverter.class)
    private List<String> portfolioUrls;

    @Column(name = "verification_doc_urls")
    @Convert(converter = StringArrayConverter.class)
    private List<String> verificationDocUrls;

    @Builder.Default
    @Column(name = "is_verified")
    private Boolean isVerified = false;

    @Column(name = "verified_at")
    private OffsetDateTime verifiedAt;

    @Column(name = "verified_by")
    private UUID verifiedBy;

    @Builder.Default
    @Column(name = "rating", precision = 3, scale = 2)
    private BigDecimal rating = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "total_orders")
    private Integer totalOrders = 0;

    @Builder.Default
    @Column(name = "total_earned")
    private Long totalEarned = 0L;

    /** Phone number for Kaspi transfers. Shown to the customer only for a DUE payment. */
    @Column(name = "kaspi_phone", length = 20)
    private String kaspiPhone;

    /** Optional bank account (KZ IBAN). Shown to the customer only for a DUE payment. */
    @Column(name = "iban", length = 34)
    private String iban;
}
