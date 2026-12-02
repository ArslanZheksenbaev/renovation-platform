package kz.stroycheck.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.MilestoneAct;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MilestoneActRepository extends JpaRepository<MilestoneAct, UUID> {

    Optional<MilestoneAct> findByMilestoneId(UUID milestoneId);

    boolean existsByMilestoneId(UUID milestoneId);

    List<MilestoneAct> findByMilestoneIdIn(Collection<UUID> milestoneIds);
}
