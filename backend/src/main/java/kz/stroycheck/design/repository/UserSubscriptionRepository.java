package kz.stroycheck.design.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.design.entity.UserSubscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface UserSubscriptionRepository extends JpaRepository<UserSubscription, UUID> {

    /** Active subscriptions, the one that ends last first. */
    @Query("SELECT s FROM UserSubscription s WHERE s.userId = :userId AND s.startsAt <= :now AND s.endsAt > :now "
            + "AND s.revokedAt IS NULL ORDER BY s.endsAt DESC")
    List<UserSubscription> findActive(@Param("userId") UUID userId, @Param("now") OffsetDateTime now);

    /** The end of the latest not revoked subscription that has not ended yet: a renewal starts there. */
    @Query("SELECT MAX(s.endsAt) FROM UserSubscription s WHERE s.userId = :userId AND s.revokedAt IS NULL "
            + "AND s.endsAt > :now")
    Optional<OffsetDateTime> findLatestEnd(@Param("userId") UUID userId, @Param("now") OffsetDateTime now);

    List<UserSubscription> findByUserIdOrderByStartsAtDesc(UUID userId);
}
