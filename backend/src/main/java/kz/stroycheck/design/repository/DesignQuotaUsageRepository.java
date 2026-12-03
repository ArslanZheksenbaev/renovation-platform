package kz.stroycheck.design.repository;

import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignQuotaUsage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Atomic quota operations (TZ-9, p. 4.2): every change is one SQL statement. */
@Repository
public interface DesignQuotaUsageRepository extends JpaRepository<DesignQuotaUsage, DesignQuotaUsage.Key> {

    /** Creates the row of the period if it does not exist yet. */
    @Modifying
    @Query(
            value = "INSERT INTO design_quota_usage (user_id, period_key, used) VALUES (:userId, :key, 0) "
                    + "ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int insertIfAbsent(@Param("userId") UUID userId, @Param("key") String key);

    /** Takes one generation; 0 updated rows means the limit is reached. */
    @Modifying
    @Query(
            value = "UPDATE design_quota_usage SET used = used + 1 "
                    + "WHERE user_id = :userId AND period_key = :key AND used < :limit",
            nativeQuery = true)
    int tryConsume(@Param("userId") UUID userId, @Param("key") String key, @Param("limit") int limit);

    /** Gives one generation back. */
    @Modifying
    @Query(
            value = "UPDATE design_quota_usage SET used = used - 1 "
                    + "WHERE user_id = :userId AND period_key = :key AND used > 0",
            nativeQuery = true)
    int refund(@Param("userId") UUID userId, @Param("key") String key);

    /** Takes the row lock of the period until the end of the transaction: requests of one user are serialized. */
    @Query(
            value = "SELECT used FROM design_quota_usage WHERE user_id = :userId AND period_key = :key FOR UPDATE",
            nativeQuery = true)
    Optional<Integer> lockRow(@Param("userId") UUID userId, @Param("key") String key);

    @Query(
            value = "SELECT used FROM design_quota_usage WHERE user_id = :userId AND period_key = :key",
            nativeQuery = true)
    Optional<Integer> findUsed(@Param("userId") UUID userId, @Param("key") String key);
}
