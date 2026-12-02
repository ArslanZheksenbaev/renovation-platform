package kz.stroycheck.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.MilestoneSplitProposal;
import kz.stroycheck.entity.SplitProposalStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MilestoneSplitProposalRepository extends JpaRepository<MilestoneSplitProposal, UUID> {

    List<MilestoneSplitProposal> findByOrderIdOrderByCreatedAtDesc(UUID orderId);

    Optional<MilestoneSplitProposal> findByIdAndOrderId(UUID id, UUID orderId);

    /** An order has at most one PENDING proposal (partial unique index in V20). */
    Optional<MilestoneSplitProposal> findFirstByOrderIdAndStatus(UUID orderId, SplitProposalStatus status);
}
