package kz.stroycheck.repository;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.entity.Contract;
import kz.stroycheck.entity.ContractStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Repository for Contract entities.
 */
@Repository
public interface ContractRepository extends JpaRepository<Contract, UUID> {

    /**
     * Find all contracts for a given order.
     */
    List<Contract> findByOrderIdOrderByCreatedAtDesc(UUID orderId);

    /**
     * Find a specific contract by ID and order ID.
     */
    Optional<Contract> findByIdAndOrderId(UUID id, UUID orderId);

    /**
     * Find the latest active (non-cancelled) contract for an order.
     */
    Optional<Contract> findFirstByOrderIdAndStatusNotOrderByCreatedAtDesc(UUID orderId, ContractStatus excludeStatus);

    /**
     * Check if an order already has a fully signed contract.
     */
    boolean existsByOrderIdAndStatus(UUID orderId, ContractStatus status);

    /**
     * Find a contract with pessimistic write lock to prevent race conditions.
     */
    /** Next value for the contract number (SC-{year}-{6 digits}). */
    @Query(value = "SELECT nextval('contract_number_seq')", nativeQuery = true)
    long nextContractNumber();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Contract c WHERE c.id = :id")
    Optional<Contract> findByIdWithLock(@Param("id") UUID id);

    /** The signed contract of an order (acts and the document package are built on it). */
    Optional<Contract> findFirstByOrderIdAndStatusOrderByCreatedAtDesc(UUID orderId, ContractStatus status);
}
