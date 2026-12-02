package kz.stroycheck.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.dto.ContractChangeDto;
import kz.stroycheck.entity.Contract;
import kz.stroycheck.entity.ContractChange;
import kz.stroycheck.entity.ContractChangeAction;
import kz.stroycheck.entity.ContractParty;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.ContractChangeRepository;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.security.OrderAccessChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Append-only contract history (TZ-3, p. 4.3). */
@Service
@RequiredArgsConstructor
public class ContractHistoryService {

    private final ContractChangeRepository changeRepository;
    private final ContractRepository contractRepository;
    private final OrderAccessChecker orderAccessChecker;
    private final Clock clock;

    /** Which side of the contract the user is; SYSTEM for {@code null}. */
    public static ContractParty partyOf(Contract contract, UUID userId) {
        if (userId == null) {
            return ContractParty.SYSTEM;
        }
        if (contract.getOrder().getCustomer().getId().equals(userId)) {
            return ContractParty.CUSTOMER;
        }
        if (contract.getOrder().getBrigade() != null
                && contract.getOrder().getBrigade().getId().equals(userId)) {
            return ContractParty.BRIGADE;
        }
        return null;
    }

    public void created(Contract contract, UUID authorId) {
        save(contract, authorId, ContractChangeAction.CREATED, null, null);
    }

    public void edited(Contract contract, UUID authorId, List<Map<String, String>> changes, String comment) {
        save(contract, authorId, ContractChangeAction.EDITED, changes, comment);
    }

    public void approved(Contract contract, UUID authorId) {
        save(contract, authorId, ContractChangeAction.APPROVED, null, null);
    }

    public void reopened(Contract contract, UUID authorId, String reason) {
        save(contract, authorId, ContractChangeAction.REOPENED, null, reason);
    }

    public void signed(Contract contract, UUID authorId) {
        save(contract, authorId, ContractChangeAction.SIGNED, null, null);
    }

    @Transactional(readOnly = true)
    public List<ContractChangeDto> list(UUID orderId, UUID contractId, UUID userId) {
        Contract contract = contractRepository
                .findByIdAndOrderId(contractId, orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CONTRACT_NOT_FOUND));
        orderAccessChecker.checkAccess(contract.getOrder(), userId);
        return changeRepository.findByContractIdOrderByCreatedAtAsc(contractId).stream()
                .map(c -> new ContractChangeDto(
                        c.getId(),
                        c.getRevision(),
                        c.getAuthorId(),
                        c.getAuthorRole(),
                        c.getAction(),
                        c.getChanges(),
                        c.getComment(),
                        c.getCreatedAt()))
                .toList();
    }

    private void save(
            Contract contract,
            UUID authorId,
            ContractChangeAction action,
            List<Map<String, String>> changes,
            String comment) {
        ContractParty role = partyOf(contract, authorId);
        changeRepository.save(ContractChange.builder()
                .contractId(contract.getId())
                .revision(contract.getRevision())
                .authorId(authorId)
                .authorRole(role != null ? role : ContractParty.SYSTEM)
                .action(action)
                .changes(changes)
                .comment(comment)
                .createdAt(OffsetDateTime.now(clock))
                .build());
    }
}
