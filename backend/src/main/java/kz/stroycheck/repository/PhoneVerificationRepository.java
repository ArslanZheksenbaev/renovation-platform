package kz.stroycheck.repository;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.PhoneVerification;
import kz.stroycheck.entity.PhoneVerificationPurpose;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface PhoneVerificationRepository extends JpaRepository<PhoneVerification, UUID> {

    /** A verification of this user only: someone else's id looks like a missing one. */
    Optional<PhoneVerification> findByIdAndUserId(UUID id, UUID userId);

    /** Row lock for confirmation: parallel attempts are serialized, so max_attempts cannot be bypassed. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PhoneVerification p WHERE p.id = :id AND p.user.id = :userId")
    Optional<PhoneVerification> findForUpdateByIdAndUserId(@Param("id") UUID id, @Param("userId") UUID userId);

    /** The latest completed change: the cooldown is counted from it. */
    Optional<PhoneVerification> findFirstByUserIdAndPurposeAndVerifiedAtIsNotNullOrderByVerifiedAtDesc(
            UUID userId, PhoneVerificationPurpose purpose);

    /** Cancels the user's unconfirmed, still valid attempts: only one attempt is active at a time. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE PhoneVerification p SET p.expiresAt = :now "
            + "WHERE p.user.id = :userId AND p.verifiedAt IS NULL AND p.expiresAt > :now")
    int expireActiveByUserId(@Param("userId") UUID userId, @Param("now") OffsetDateTime now);
}
