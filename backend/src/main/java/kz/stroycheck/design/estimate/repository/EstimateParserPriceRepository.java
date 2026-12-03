package kz.stroycheck.design.estimate.repository;

import java.time.OffsetDateTime;
import kz.stroycheck.design.estimate.entity.EstimateParserPrice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface EstimateParserPriceRepository extends JpaRepository<EstimateParserPrice, String> {

    @Query("SELECT MAX(p.updatedAt) FROM EstimateParserPrice p")
    OffsetDateTime findLatestUpdate();
}
