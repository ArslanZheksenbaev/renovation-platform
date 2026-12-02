package kz.stroycheck.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.MilestoneStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Repository for Milestone entity operations.
 */
@Repository
public interface MilestoneRepository extends JpaRepository<Milestone, UUID> {

    List<Milestone> findByOrderIdOrderBySortOrderAsc(UUID orderId);

    long countByOrderId(UUID orderId);

    long countByOrderIdAndStatus(UUID orderId, MilestoneStatus status);

    @Query(
            """
        SELECT m FROM Milestone m
        JOIN FETCH m.order o
        JOIN FETCH o.customer
        WHERE m.status = :status AND m.autoConfirmAt <= :autoConfirmAt
    """)
    Page<Milestone> findByStatusAndAutoConfirmAtBefore(
            @Param("status") MilestoneStatus status,
            @Param("autoConfirmAt") OffsetDateTime autoConfirmAt,
            Pageable pageable);

    /** REWORK milestones whose admin deadline passed and nobody was notified yet. */
    @Query("SELECT m.id FROM Milestone m WHERE m.status = kz.stroycheck.entity.MilestoneStatus.REWORK "
            + "AND m.reworkDueAt IS NOT NULL AND m.reworkDueAt <= :now AND m.reworkOverdueNotifiedAt IS NULL")
    java.util.List<java.util.UUID> findOverdueReworkIds(@Param("now") OffsetDateTime now, Pageable pageable);

    /** Number of milestones per order for a set of orders: rows of {orderId, count}. */
    @Query("SELECT m.order.id, COUNT(m) FROM Milestone m WHERE m.order.id IN :orderIds GROUP BY m.order.id")
    java.util.List<Object[]> countByOrderIds(@Param("orderIds") java.util.Collection<java.util.UUID> orderIds);

    @Query("SELECT COALESCE(SUM(m.amount), 0) FROM Milestone m WHERE m.order.id = :orderId")
    long sumAmountByOrderId(UUID orderId);
}
