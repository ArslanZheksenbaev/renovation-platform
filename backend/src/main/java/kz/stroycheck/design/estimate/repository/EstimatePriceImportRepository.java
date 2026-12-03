package kz.stroycheck.design.estimate.repository;

import java.util.List;
import java.util.UUID;
import kz.stroycheck.design.estimate.entity.EstimatePriceImport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface EstimatePriceImportRepository extends JpaRepository<EstimatePriceImport, UUID> {

    boolean existsByRunId(String runId);

    List<EstimatePriceImport> findAllByOrderByImportedAtDesc();
}
