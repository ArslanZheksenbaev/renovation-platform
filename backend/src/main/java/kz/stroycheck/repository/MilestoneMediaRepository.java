package kz.stroycheck.repository;

import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.MilestoneMedia;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Repository for MilestoneMedia entity operations.
 */
@Repository
public interface MilestoneMediaRepository extends JpaRepository<MilestoneMedia, UUID> {

    List<MilestoneMedia> findByMilestoneId(UUID milestoneId);

    long countByMilestoneId(UUID milestoneId);
}
