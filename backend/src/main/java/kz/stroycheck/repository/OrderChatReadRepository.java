package kz.stroycheck.repository;

import java.time.OffsetDateTime;
import java.util.UUID;
import kz.stroycheck.entity.OrderChatRead;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface OrderChatReadRepository extends JpaRepository<OrderChatRead, OrderChatRead.Key> {

    /** Sets last_read_at (never moves it back); a race of two first reads cannot violate the key. */
    @Modifying
    @Query(
            value = "INSERT INTO order_chat_reads (order_id, user_id, last_read_at) VALUES (:orderId, :userId, :at) "
                    + "ON CONFLICT (order_id, user_id) DO UPDATE SET last_read_at = "
                    + "GREATEST(order_chat_reads.last_read_at, EXCLUDED.last_read_at)",
            nativeQuery = true)
    void upsert(@Param("orderId") UUID orderId, @Param("userId") UUID userId, @Param("at") OffsetDateTime at);
}
