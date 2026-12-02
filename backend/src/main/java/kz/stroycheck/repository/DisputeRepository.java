package kz.stroycheck.repository;

import java.util.UUID;
import kz.stroycheck.entity.Dispute;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DisputeRepository extends JpaRepository<Dispute, UUID> {

    @Override
    @EntityGraph(attributePaths = {"order", "milestone", "raisedBy"})
    Page<Dispute> findAll(Pageable pageable);

    @EntityGraph(attributePaths = {"order", "milestone", "raisedBy"})
    Page<Dispute> findByOrderBrigadeId(UUID brigadeId, Pageable pageable);

    @EntityGraph(attributePaths = {"order", "milestone", "raisedBy"})
    Page<Dispute> findByOrderCustomerId(UUID customerId, Pageable pageable);

    boolean existsByMilestoneIdAndStatusIn(
            UUID milestoneId, java.util.Collection<kz.stroycheck.entity.DisputeStatus> statuses);

    /** Disputes still in the negotiation phase that were opened at or before {@code cutoff}. */
    @org.springframework.data.jpa.repository.Query(
            "SELECT d.id FROM Dispute d WHERE d.status IN :statuses AND d.createdAt <= :cutoff ORDER BY d.createdAt")
    java.util.List<UUID> findIdsOpenedBefore(
            @org.springframework.data.repository.query.Param("statuses")
                    java.util.Collection<kz.stroycheck.entity.DisputeStatus> statuses,
            @org.springframework.data.repository.query.Param("cutoff") java.time.OffsetDateTime cutoff,
            Pageable pageable);

    /** Latest resolved dispute of a milestone: the act cites the decision that accepted it. */
    java.util.Optional<kz.stroycheck.entity.Dispute> findFirstByMilestoneIdAndTypeAndStatusOrderByResolvedAtDesc(
            UUID milestoneId, kz.stroycheck.entity.DisputeType type, kz.stroycheck.entity.DisputeStatus status);
}
