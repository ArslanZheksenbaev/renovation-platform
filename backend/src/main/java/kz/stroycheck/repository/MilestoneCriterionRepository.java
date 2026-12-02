package kz.stroycheck.repository;

import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.CriterionState;
import kz.stroycheck.entity.MilestoneCriterion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface MilestoneCriterionRepository extends JpaRepository<MilestoneCriterion, UUID> {

    List<MilestoneCriterion> findByMilestoneIdOrderBySortOrderAsc(UUID milestoneId);

    /** Criteria of all milestones of an order with the milestone fetched (usable outside a transaction). */
    @Query("SELECT c FROM MilestoneCriterion c JOIN FETCH c.milestone m "
            + "WHERE m.order.id = :orderId AND c.state = :state ORDER BY m.sortOrder ASC, c.sortOrder ASC")
    List<MilestoneCriterion> findByOrderIdAndState(
            @Param("orderId") UUID orderId, @Param("state") CriterionState state);

    /** Titles of milestones of the order that have no ACTIVE criterion. */
    @Query("SELECT m.title FROM Milestone m WHERE m.order.id = :orderId AND NOT EXISTS ("
            + "SELECT c FROM MilestoneCriterion c WHERE c.milestone = m "
            + "AND c.state = kz.stroycheck.entity.CriterionState.ACTIVE) ORDER BY m.sortOrder ASC")
    List<String> findMilestonesWithoutCriteria(@Param("orderId") UUID orderId);
}
