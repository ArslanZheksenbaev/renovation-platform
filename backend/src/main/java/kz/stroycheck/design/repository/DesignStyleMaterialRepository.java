package kz.stroycheck.design.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignStyleMaterial;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DesignStyleMaterialRepository extends JpaRepository<DesignStyleMaterial, UUID> {

    List<DesignStyleMaterial> findByStyleCode(String styleCode);

    List<DesignStyleMaterial> findByStyleCodeIn(Collection<String> styleCodes);
}
