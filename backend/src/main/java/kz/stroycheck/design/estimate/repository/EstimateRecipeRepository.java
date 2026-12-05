package kz.stroycheck.design.estimate.repository;

import java.util.UUID;
import kz.stroycheck.design.estimate.entity.EstimateRecipe;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface EstimateRecipeRepository extends JpaRepository<EstimateRecipe, UUID> {}
