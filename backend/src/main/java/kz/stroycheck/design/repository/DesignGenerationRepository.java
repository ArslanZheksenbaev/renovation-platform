package kz.stroycheck.design.repository;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface DesignGenerationRepository extends JpaRepository<DesignGeneration, UUID> {

    Optional<DesignGeneration> findByIdAndUserId(UUID id, UUID userId);

    Page<DesignGeneration> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    long countByUserIdAndStatusIn(UUID userId, Collection<DesignGenerationStatus> statuses);

    /** Row lock for status transitions: the consumer, the watchdog and the user may act at the same time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM DesignGeneration g WHERE g.id = :id")
    Optional<DesignGeneration> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Atomic capture by the worker: only one of the (possibly repeated) Kafka messages gets 1.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value = "UPDATE design_generations SET status = 'PROCESSING', started_at = :now, version = version + 1 "
                    + "WHERE id = :id AND status = 'QUEUED'",
            nativeQuery = true)
    int claimForProcessing(@Param("id") UUID id, @Param("now") OffsetDateTime now);

    /** Generations the worker did not finish in time (see DesignGenerationWatchdog). */
    @Query(
            "SELECT g.id FROM DesignGeneration g WHERE (g.status = kz.stroycheck.design.entity.DesignGenerationStatus.PROCESSING "
                    + "AND g.startedAt < :processingBefore) OR (g.status = kz.stroycheck.design.entity.DesignGenerationStatus.QUEUED "
                    + "AND g.createdAt < :queuedBefore) ORDER BY g.createdAt ASC")
    List<UUID> findStuckIds(
            @Param("processingBefore") OffsetDateTime processingBefore,
            @Param("queuedBefore") OffsetDateTime queuedBefore,
            Pageable pageable);
}
