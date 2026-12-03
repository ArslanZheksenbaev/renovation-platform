package kz.stroycheck.design.estimate.repository;

import kz.stroycheck.design.estimate.entity.EstimateRegion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface EstimateRegionRepository extends JpaRepository<EstimateRegion, String> {}
