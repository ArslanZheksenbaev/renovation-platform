package kz.stroycheck.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.StagePayment;
import kz.stroycheck.entity.StagePaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface StagePaymentRepository extends JpaRepository<StagePayment, UUID> {

    @EntityGraph(attributePaths = {"milestone", "milestone.order"})
    Optional<StagePayment> findByMilestoneId(UUID milestoneId);

    @EntityGraph(attributePaths = {"milestone"})
    @Query("SELECT p FROM StagePayment p WHERE p.milestone.order.id = :orderId ORDER BY p.milestone.sortOrder ASC")
    List<StagePayment> findByOrderId(@Param("orderId") UUID orderId);

    @Query("SELECT COUNT(p) FROM StagePayment p WHERE p.milestone.order.id = :orderId AND p.status = :status")
    long countByOrderIdAndStatus(@Param("orderId") UUID orderId, @Param("status") StagePaymentStatus status);

    @Query("SELECT COALESCE(SUM(p.amount), 0) FROM StagePayment p "
            + "WHERE p.milestone.order.id = :orderId AND p.milestone.sortOrder < :sortOrder "
            + "AND p.status IN :statuses")
    java.math.BigDecimal sumUnpaidBefore(
            @Param("orderId") UUID orderId,
            @Param("sortOrder") Integer sortOrder,
            @Param("statuses") List<StagePaymentStatus> statuses);

    /** Payments of all orders where the user is the customer or the brigade. */
    @EntityGraph(attributePaths = {"milestone", "milestone.order"})
    @Query(
            value = "SELECT p FROM StagePayment p WHERE p.status <> kz.stroycheck.entity.StagePaymentStatus.NOT_DUE "
                    + "AND (p.milestone.order.customer.id = :userId OR p.milestone.order.brigade.id = :userId)",
            countQuery =
                    "SELECT COUNT(p) FROM StagePayment p WHERE p.status <> kz.stroycheck.entity.StagePaymentStatus.NOT_DUE "
                            + "AND (p.milestone.order.customer.id = :userId OR p.milestone.order.brigade.id = :userId)")
    Page<StagePayment> findForUser(@Param("userId") UUID userId, Pageable pageable);

    /** Payments that should get the "auto-confirm soon" warning. */
    @Query("SELECT p.id FROM StagePayment p WHERE p.status = kz.stroycheck.entity.StagePaymentStatus.MARKED_PAID "
            + "AND p.autoConfirmWarnedAt IS NULL AND p.autoConfirmAt <= :warnThreshold")
    List<UUID> findIdsToWarn(@Param("warnThreshold") OffsetDateTime warnThreshold, Pageable pageable);

    /**
     * Payments ready for auto-confirmation: deadline passed AND the warning was sent at least
     * {@code warn-before} ago (no auto-confirmation without a warning).
     */
    @Query("SELECT p.id FROM StagePayment p WHERE p.status = kz.stroycheck.entity.StagePaymentStatus.MARKED_PAID "
            + "AND p.autoConfirmAt <= :now AND p.autoConfirmWarnedAt IS NOT NULL "
            + "AND p.autoConfirmWarnedAt <= :warnedBefore")
    List<UUID> findIdsToAutoConfirm(
            @Param("now") OffsetDateTime now, @Param("warnedBefore") OffsetDateTime warnedBefore, Pageable pageable);

    /** Payments in {@code status} since before {@code since} that were not reminded after {@code remindedBefore}. */
    @Query("SELECT p.id FROM StagePayment p WHERE p.status = :status "
            + "AND ((p.status = kz.stroycheck.entity.StagePaymentStatus.DUE AND p.dueAt <= :since) "
            + "  OR (p.status = kz.stroycheck.entity.StagePaymentStatus.MARKED_PAID AND p.markedPaidAt <= :since)) "
            + "AND (p.lastRemindedAt IS NULL OR p.lastRemindedAt <= :remindedBefore)")
    List<UUID> findIdsToRemind(
            @Param("status") StagePaymentStatus status,
            @Param("since") OffsetDateTime since,
            @Param("remindedBefore") OffsetDateTime remindedBefore,
            Pageable pageable);
}
