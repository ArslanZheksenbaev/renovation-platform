package kz.stroycheck.design.estimate.repository;

import java.time.OffsetDateTime;
import java.util.List;
import kz.stroycheck.design.estimate.entity.EstimateItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface EstimateItemRepository extends JpaRepository<EstimateItem, String> {

    List<EstimateItem> findAllByOrderByKindAscNameRuAsc();

    /** Parser categories that at least one active item is bound to. */
    @Query(
            "SELECT DISTINCT i.parserCategory FROM EstimateItem i WHERE i.active = true AND i.parserCategory IS NOT NULL")
    List<String> findActiveParserCategories();

    @Query("SELECT MAX(i.updatedAt) FROM EstimateItem i")
    OffsetDateTime findLatestUpdate();
}
