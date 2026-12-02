package kz.stroycheck.repository;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.SmsVerification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Repository for SMS verification codes.
 */
@Repository
public interface SmsVerificationRepository extends JpaRepository<SmsVerification, UUID> {

    /**
     * Find the latest unverified SMS code for a contract and user.
     */
    Optional<SmsVerification> findFirstByContractIdAndUserIdAndVerifiedAtIsNullOrderByCreatedAtDesc(
            UUID contractId, UUID userId);

    /**
     * Count recent SMS requests by user (for rate limiting).
     *
     * @param userId    user ID
     * @param after     timestamp to count from
     * @return number of SMS codes sent after the given timestamp
     */
    long countByUserIdAndCreatedAtAfter(UUID userId, OffsetDateTime after);

    /**
     * Count recent SMS requests for a specific contract by user (for rate limiting per contract).
     */
    long countByContractIdAndUserIdAndCreatedAtAfter(UUID contractId, UUID userId, OffsetDateTime after);

    /** Verified codes of a contract = its signatures, in signing order. */
    java.util.List<SmsVerification> findByContractIdAndVerifiedAtIsNotNullOrderByVerifiedAtAsc(UUID contractId);

    /** Expires the unused, still valid signature codes of the user (after a phone change, TZ-6). */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE SmsVerification s SET s.expiresAt = :now "
            + "WHERE s.user.id = :userId AND s.verifiedAt IS NULL AND s.expiresAt > :now")
    int expireUnusedByUserId(@Param("userId") UUID userId, @Param("now") OffsetDateTime now);
}
