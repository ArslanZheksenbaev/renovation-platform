package kz.stroycheck.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.EscrowTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

/**
 * Repository for EscrowTransaction entity operations.
 */
@Repository
public interface EscrowRepository extends JpaRepository<EscrowTransaction, UUID> {

    List<EscrowTransaction> findByOrderIdOrderByCreatedAtDesc(UUID orderId);

    Optional<EscrowTransaction> findByIdempotencyKey(String idempotencyKey);

    boolean existsByIdempotencyKey(String idempotencyKey);

    @Query(
            """
        SELECT COALESCE(SUM(et.amount), 0) FROM EscrowTransaction et
        WHERE et.order.id = :orderId
        AND et.type = 'DEPOSIT'
        AND et.status = 'COMPLETED'
    """)
    long sumCompletedDeposits(UUID orderId);

    @Query(
            """
        SELECT COALESCE(SUM(et.amount), 0) FROM EscrowTransaction et
        WHERE et.order.id = :orderId
        AND et.type = 'RELEASE'
        AND et.status = 'COMPLETED'
    """)
    long sumCompletedReleases(UUID orderId);
}
