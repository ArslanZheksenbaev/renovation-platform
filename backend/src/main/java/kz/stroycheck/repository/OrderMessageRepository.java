package kz.stroycheck.repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.OrderMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface OrderMessageRepository extends JpaRepository<OrderMessage, UUID> {

    /** Transaction-scoped advisory lock serialising writers and readers of one conversation. */
    @Query(value = "SELECT CAST(pg_advisory_xact_lock(hashtextextended(:key, 0)) AS text)", nativeQuery = true)
    String lockConversation(@Param("key") String key);

    /** Newest messages of the conversation, newest first. */
    @Query("SELECT m FROM OrderMessage m JOIN FETCH m.sender WHERE m.order.id = :orderId AND m.brigade.id = :brigadeId "
            + "ORDER BY m.createdAt DESC, m.id DESC")
    List<OrderMessage> findLatest(
            @Param("orderId") UUID orderId, @Param("brigadeId") UUID brigadeId, Pageable pageable);

    /** Messages older than the cursor (created_at, id), newest first. */
    @Query("SELECT m FROM OrderMessage m JOIN FETCH m.sender WHERE m.order.id = :orderId AND m.brigade.id = :brigadeId "
            + "AND (m.createdAt < :ts OR (m.createdAt = :ts AND m.id < :id)) "
            + "ORDER BY m.createdAt DESC, m.id DESC")
    List<OrderMessage> findOlder(
            @Param("orderId") UUID orderId,
            @Param("brigadeId") UUID brigadeId,
            @Param("ts") OffsetDateTime ts,
            @Param("id") UUID id,
            Pageable pageable);

    /** Messages newer than the cursor (created_at, id), oldest first. */
    @Query("SELECT m FROM OrderMessage m JOIN FETCH m.sender WHERE m.order.id = :orderId AND m.brigade.id = :brigadeId "
            + "AND (m.createdAt > :ts OR (m.createdAt = :ts AND m.id > :id)) "
            + "ORDER BY m.createdAt ASC, m.id ASC")
    List<OrderMessage> findNewer(
            @Param("orderId") UUID orderId,
            @Param("brigadeId") UUID brigadeId,
            @Param("ts") OffsetDateTime ts,
            @Param("id") UUID id,
            Pageable pageable);

    /** Cursor message; empty if it belongs to another order or another brigade's conversation. */
    @Query("SELECT m FROM OrderMessage m WHERE m.id = :id AND m.order.id = :orderId AND m.brigade.id = :brigadeId")
    Optional<OrderMessage> findInConversation(
            @Param("id") UUID id, @Param("orderId") UUID orderId, @Param("brigadeId") UUID brigadeId);

    @Query("SELECT MAX(m.createdAt) FROM OrderMessage m WHERE m.order.id = :orderId AND m.brigade.id = :brigadeId")
    Optional<OffsetDateTime> findLastMessageAt(@Param("orderId") UUID orderId, @Param("brigadeId") UUID brigadeId);

    /** Messages from the other side of the conversation: all of them (the user has never opened the chat). */
    @Query("SELECT COUNT(m) FROM OrderMessage m WHERE m.order.id = :orderId AND m.brigade.id = :brigadeId "
            + "AND m.sender.id <> :userId")
    long countUnread(@Param("orderId") UUID orderId, @Param("brigadeId") UUID brigadeId, @Param("userId") UUID userId);

    /** Messages from the other side created after {@code since}. */
    @Query("SELECT COUNT(m) FROM OrderMessage m WHERE m.order.id = :orderId AND m.brigade.id = :brigadeId "
            + "AND m.sender.id <> :userId AND m.createdAt > :since")
    long countUnreadSince(
            @Param("orderId") UUID orderId,
            @Param("brigadeId") UUID brigadeId,
            @Param("userId") UUID userId,
            @Param("since") OffsetDateTime since);

    /**
     * Unread messages for a set of orders in one query: rows of {orderId, count}. Only the conversation with the
     * order's current brigade counts; orders without unread messages are absent.
     */
    @Query("SELECT m.order.id, COUNT(m) FROM OrderMessage m "
            + "LEFT JOIN OrderChatRead r ON r.id.orderId = m.order.id AND r.id.userId = :userId "
            + "WHERE m.order.id IN :orderIds AND m.brigade.id = m.order.brigade.id AND m.sender.id <> :userId "
            + "AND (r.lastReadAt IS NULL OR m.createdAt > r.lastReadAt) GROUP BY m.order.id")
    List<Object[]> countUnreadByOrderIds(@Param("userId") UUID userId, @Param("orderIds") Collection<UUID> orderIds);
}
