package kz.stroycheck.design.repository;

import java.util.List;
import kz.stroycheck.design.entity.DesignMaterial;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DesignMaterialRepository extends JpaRepository<DesignMaterial, String> {

    List<DesignMaterial> findByActiveTrue();
}
