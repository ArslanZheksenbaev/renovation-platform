package kz.stroycheck.repository;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.EmailVerification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Repository for email verification tokens.
 */
@Repository
public interface EmailVerificationRepository extends JpaRepository<EmailVerification, UUID> {

    /**
     * Find a verification by its unique token.
     */
    Optional<EmailVerification> findByToken(String token);

    /**
     * Find the latest unverified token for a user.
     */
    Optional<EmailVerification> findFirstByUserIdAndVerifiedAtIsNullOrderByCreatedAtDesc(UUID userId);

    /**
     * Count recent verification emails sent to a user (for rate limiting).
     */
    long countByUserIdAndCreatedAtAfter(UUID userId, OffsetDateTime after);

    /**
     * Delete all expired and unverified tokens (cleanup).
     */
    void deleteByExpiresAtBeforeAndVerifiedAtIsNull(OffsetDateTime before);
}
