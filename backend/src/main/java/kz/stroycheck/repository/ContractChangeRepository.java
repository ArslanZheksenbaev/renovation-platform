package kz.stroycheck.repository;

import java.util.List;
import java.util.UUID;
import kz.stroycheck.entity.ContractChange;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ContractChangeRepository extends JpaRepository<ContractChange, UUID> {

    List<ContractChange> findByContractIdOrderByCreatedAtAsc(UUID contractId);
}
