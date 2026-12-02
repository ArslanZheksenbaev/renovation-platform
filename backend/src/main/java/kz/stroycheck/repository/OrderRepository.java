package kz.stroycheck.repository;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Repository for Order entity operations.
 */
@Repository
public interface OrderRepository extends JpaRepository<Order, UUID> {

    @EntityGraph(attributePaths = {"customer", "brigade"})
    Page<Order> findByCustomerIdOrderByCreatedAtDesc(UUID customerId, Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "brigade"})
    Page<Order> findByBrigadeIdOrderByCreatedAtDesc(UUID brigadeId, Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "brigade"})
    Page<Order> findByCustomerIdAndStatusOrderByCreatedAtDesc(UUID customerId, OrderStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "brigade"})
    Page<Order> findByBrigadeIdAndStatusOrderByCreatedAtDesc(UUID brigadeId, OrderStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "brigade"})
    @Query("SELECT o FROM Order o WHERE o.status = :status ORDER BY o.createdAt DESC")
    Page<Order> findByStatus(OrderStatus status, Pageable pageable);

    /** Row lock for mutations of published orders and responses; milestones load lazily afterwards. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") UUID id);

    @Query("SELECT o FROM Order o LEFT JOIN FETCH o.milestones WHERE o.id = :id")
    Optional<Order> findByIdWithMilestones(UUID id);

    long countByStatus(OrderStatus status);

    /** Loads the customers of the given orders in one query (the orders are already managed: no N+1 later). */
    @Query("SELECT o FROM Order o JOIN FETCH o.customer WHERE o.id IN :ids")
    List<Order> findByIdInWithCustomer(@Param("ids") java.util.Collection<UUID> ids);

    long countByCustomerIdAndStatus(UUID customerId, OrderStatus status);

    /** PUBLISHED orders whose publication period has passed (TZ-4). */
    @Query(
            "SELECT o.id FROM Order o WHERE o.status = kz.stroycheck.entity.OrderStatus.PUBLISHED "
                    + "AND o.publicationExpiresAt IS NOT NULL AND o.publicationExpiresAt <= :now ORDER BY o.publicationExpiresAt ASC")
    List<UUID> findExpiredPublishedIds(@Param("now") OffsetDateTime now, Pageable pageable);

    /**
     * Feed of published orders (TZ-4). {@code specs} is a comma-separated list of {@code Specialization} names
     * (ignored when {@code anySpec}); {@code city} is optional; {@code sort}: {@code amount} or anything else
     * for newest first.
     */
    @Query(
            value = "SELECT o.* FROM orders o WHERE o.status = 'PUBLISHED' AND o.publication_expires_at > :now "
                    + "AND (CAST(:city AS text) IS NULL OR lower(o.city) = lower(CAST(:city AS text))) "
                    + "AND (CAST(:anySpec AS boolean) "
                    + "OR string_to_array(regexp_replace(o.specializations, '[^A-Z,]', '', 'g'), ',') && string_to_array(CAST(:specs AS text), ',')) "
                    + "ORDER BY CASE WHEN CAST(:sort AS text) = 'amount' THEN o.total_amount END DESC NULLS LAST, "
                    + "o.published_at DESC",
            countQuery =
                    "SELECT COUNT(*) FROM orders o WHERE o.status = 'PUBLISHED' AND o.publication_expires_at > :now "
                            + "AND (CAST(:city AS text) IS NULL OR lower(o.city) = lower(CAST(:city AS text))) "
                            + "AND (CAST(:anySpec AS boolean) "
                            + "OR string_to_array(regexp_replace(o.specializations, '[^A-Z,]', '', 'g'), ',') && string_to_array(CAST(:specs AS text), ','))",
            nativeQuery = true)
    Page<Order> findFeed(
            @Param("now") OffsetDateTime now,
            @Param("city") String city,
            @Param("anySpec") boolean anySpec,
            @Param("specs") String specs,
            @Param("sort") String sort,
            Pageable pageable);

    @Query("SELECT COALESCE(SUM(o.totalAmount), 0) FROM Order o WHERE o.status = 'COMPLETED'")
    long sumCompletedOrderAmounts();
}
