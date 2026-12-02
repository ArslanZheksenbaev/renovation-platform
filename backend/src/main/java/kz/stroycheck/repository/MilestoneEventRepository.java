package kz.stroycheck.repository;

import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.MilestoneEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Append-only: only save and read methods are used. */
@Repository
public interface MilestoneEventRepository extends JpaRepository<MilestoneEvent, UUID> {

    List<MilestoneEvent> findByMilestoneIdOrderByCreatedAtAsc(UUID milestoneId);

    @Query("SELECT COUNT(e) > 0 FROM MilestoneEvent e WHERE e.milestoneId IN "
            + "(SELECT m.id FROM Milestone m WHERE m.order.id = :orderId)")
    boolean existsForOrder(@Param("orderId") UUID orderId);

    /** The whole journal of an order, for the document package. */
    @Query("SELECT e FROM MilestoneEvent e WHERE e.milestoneId IN "
            + "(SELECT m.id FROM Milestone m WHERE m.order.id = :orderId) ORDER BY e.createdAt ASC")
    List<MilestoneEvent> findByOrderId(@Param("orderId") UUID orderId);
}
