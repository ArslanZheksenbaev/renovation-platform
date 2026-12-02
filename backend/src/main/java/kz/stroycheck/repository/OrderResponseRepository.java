package kz.stroycheck.repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.OrderResponse;
import kz.stroycheck.entity.OrderResponseStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface OrderResponseRepository extends JpaRepository<OrderResponse, UUID> {

    @EntityGraph(attributePaths = {"brigade"})
    List<OrderResponse> findByOrderIdOrderByCreatedAtDesc(UUID orderId);

    @EntityGraph(attributePaths = {"brigade"})
    List<OrderResponse> findByOrderIdAndBrigadeIdOrderByCreatedAtDesc(UUID orderId, UUID brigadeId);

    @EntityGraph(attributePaths = {"brigade", "order"})
    Optional<OrderResponse> findByIdAndOrderId(UUID id, UUID orderId);

    /** At most one PENDING response per (order, brigade): partial unique index in V21. */
    @EntityGraph(attributePaths = {"brigade"})
    Optional<OrderResponse> findFirstByOrderIdAndBrigadeIdAndStatus(
            UUID orderId, UUID brigadeId, OrderResponseStatus status);

    @EntityGraph(attributePaths = {"brigade"})
    List<OrderResponse> findByOrderIdAndStatus(UUID orderId, OrderResponseStatus status);

    long countByOrderIdAndStatus(UUID orderId, OrderResponseStatus status);

    long countByBrigadeIdAndStatus(UUID brigadeId, OrderResponseStatus status);

    /** Was the brigade's response rejected during the current publication of the order? */
    @Query("SELECT COUNT(r) > 0 FROM OrderResponse r WHERE r.order.id = :orderId AND r.brigade.id = :brigadeId "
            + "AND r.status = kz.stroycheck.entity.OrderResponseStatus.REJECTED AND r.decidedAt >= :since")
    boolean existsRejectedSince(
            @Param("orderId") UUID orderId, @Param("brigadeId") UUID brigadeId, @Param("since") OffsetDateTime since);

    /** The most recent response of the brigade to the order (any status). */
    @EntityGraph(attributePaths = {"brigade"})
    Optional<OrderResponse> findFirstByOrderIdAndBrigadeIdOrderByCreatedAtDesc(UUID orderId, UUID brigadeId);

    @EntityGraph(attributePaths = {"brigade", "order"})
    Page<OrderResponse> findByBrigadeIdOrderByCreatedAtDesc(UUID brigadeId, Pageable pageable);

    @EntityGraph(attributePaths = {"brigade", "order"})
    Page<OrderResponse> findByBrigadeIdAndStatusOrderByCreatedAtDesc(
            UUID brigadeId, OrderResponseStatus status, Pageable pageable);

    /** Number of PENDING responses per order for a set of orders: rows of {orderId, count}. */
    @Query("SELECT r.order.id, COUNT(r) FROM OrderResponse r WHERE r.order.id IN :orderIds "
            + "AND r.status = kz.stroycheck.entity.OrderResponseStatus.PENDING GROUP BY r.order.id")
    List<Object[]> countPendingByOrderIds(@Param("orderIds") Collection<UUID> orderIds);

    /** Responses of the brigade to a set of orders, oldest first: rows of {orderId, status, decidedAt}. */
    @Query("SELECT r.order.id, r.status, r.decidedAt FROM OrderResponse r WHERE r.brigade.id = :brigadeId "
            + "AND r.order.id IN :orderIds ORDER BY r.createdAt ASC")
    List<Object[]> findStatusesByBrigadeAndOrderIds(
            @Param("brigadeId") UUID brigadeId, @Param("orderIds") Collection<UUID> orderIds);
}
