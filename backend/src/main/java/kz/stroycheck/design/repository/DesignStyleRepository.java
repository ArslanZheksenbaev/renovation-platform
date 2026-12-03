package kz.stroycheck.design.repository;

import java.util.List;
import kz.stroycheck.design.entity.DesignStyle;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DesignStyleRepository extends JpaRepository<DesignStyle, String> {

    List<DesignStyle> findByActiveTrueOrderBySortOrderAsc();
}
