package kz.stroycheck.design.estimate.repository;

import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.design.estimate.entity.DesignEstimate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DesignEstimateRepository extends JpaRepository<DesignEstimate, UUID> {

    Optional<DesignEstimate> findByGenerationId(UUID generationId);
}
