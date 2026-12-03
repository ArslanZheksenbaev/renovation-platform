package kz.stroycheck.design.repository;

import java.util.List;
import java.util.UUID;
import kz.stroycheck.design.entity.DesignGenerationMaterial;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DesignGenerationMaterialRepository
        extends JpaRepository<DesignGenerationMaterial, DesignGenerationMaterial.Key> {

    List<DesignGenerationMaterial> findByGenerationId(UUID generationId);
}
