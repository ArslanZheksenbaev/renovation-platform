package kz.stroycheck.service;

import java.util.UUID;
import kz.stroycheck.entity.ContractStatus;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.repository.ContractRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Work on an order starts only after the contract is signed by both parties (TZ-3, section 5).
 * {@code stroycheck.contracts.require-signed-for-work=false} switches the check off (tests, old orders).
 */
@Component
public class ContractGate {

    private final ContractRepository contractRepository;
    private final boolean requireSignedForWork;

    public ContractGate(
            ContractRepository contractRepository,
            @Value("${stroycheck.contracts.require-signed-for-work:true}") boolean requireSignedForWork) {
        this.contractRepository = contractRepository;
        this.requireSignedForWork = requireSignedForWork;
    }

    public void requireSignedContract(UUID orderId) {
        if (requireSignedForWork
                && !contractRepository.existsByOrderIdAndStatus(orderId, ContractStatus.FULLY_SIGNED)) {
            throw new BusinessException(ErrorCode.CONTRACT_NOT_SIGNED);
        }
    }
}
