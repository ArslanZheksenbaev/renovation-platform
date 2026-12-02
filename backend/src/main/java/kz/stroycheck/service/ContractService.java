package kz.stroycheck.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.dto.ContractDto;
import kz.stroycheck.entity.Contract;
import kz.stroycheck.entity.ContractStatus;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.security.OrderAccessChecker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Contract lifecycle: creation of the draft, querying and PDF access (TZ-3).
 * Negotiation is handled by {@link ContractWorkflowService}, signing by {@link ContractSigningService}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContractService {

    private final ContractPdfService contractPdfService;
    private final ContractRepository contractRepository;
    private final OrderRepository orderRepository;
    private final OrderAccessChecker orderAccessChecker;
    private final ContractHistoryService historyService;
    private final Clock clock;

    /**
     * Creates the contract draft for an order the brigade has accepted. Everything already known is filled in:
     * parties from their accounts, work description, address and amount from the order, dates from the milestones.
     * Returns the existing draft if there is one.
     */
    @Transactional
    public ContractDto createDraftContract(UUID orderId, UUID userId) {
        Order order = findOrderAndCheckAccess(orderId, userId);
        if (!order.getCustomer().getId().equals(userId)) {
            throw new ForbiddenException("Only the customer can create the contract");
        }

        Optional<Contract> active = contractRepository.findFirstByOrderIdAndStatusNotOrderByCreatedAtDesc(
                orderId, ContractStatus.CANCELLED);
        if (active.isPresent()) {
            if (active.get().getStatus() == ContractStatus.FULLY_SIGNED) {
                throw new BusinessException(
                        ErrorCode.CONTRACT_ALREADY_SIGNED, "This order already has a fully signed contract");
            }
            log.info("Active contract already exists for orderId={}, returning it", orderId);
            return toDto(active.get());
        }

        if (order.getStatus() != OrderStatus.ACTIVE || order.getBrigade() == null) {
            throw new BusinessException(
                    ErrorCode.ORDER_INVALID_STATUS_TRANSITION,
                    "A contract can be created only after the brigade has accepted the order");
        }

        LocalDate today = LocalDate.now(clock);
        User customer = order.getCustomer();
        User brigade = order.getBrigade();
        LocalDate endDate = order.getMilestones().stream()
                .map(Milestone::getDueDate)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);

        Contract contract = Contract.builder()
                .order(order)
                .number(String.format("SC-%d-%06d", today.getYear(), contractRepository.nextContractNumber()))
                .status(ContractStatus.PENDING_FILLING)
                .isCustomerReady(false)
                .isBrigadierReady(false)
                .customerFullName(customer.getFullName())
                .customerIin(customer.getIin())
                .customerPhone(customer.getPhone())
                .brigadeFullName(brigade.getFullName())
                .brigadeIin(brigade.getIin())
                .brigadePhone(brigade.getPhone())
                .workDescription(workDescription(order))
                .workAddress(order.getAddress())
                .workCity(order.getCity())
                .totalAmount(order.getTotalAmount())
                .startDate(today)
                .endDate(endDate != null && !endDate.isBefore(today) ? endDate : null)
                .build();
        contract = contractRepository.save(contract);
        historyService.created(contract, userId);

        log.info(
                "Contract draft created: contractId={}, number={}, orderId={}",
                contract.getId(),
                contract.getNumber(),
                orderId);
        return toDto(contract);
    }

    @Transactional(readOnly = true)
    public ContractDto getContract(UUID orderId, UUID userId, UUID contractId) {
        findOrderAndCheckAccess(orderId, userId);
        return toDto(findContract(orderId, contractId));
    }

    @Transactional(readOnly = true)
    public List<ContractDto> listContracts(UUID orderId, UUID userId) {
        findOrderAndCheckAccess(orderId, userId);
        return contractRepository.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .map(ContractService::toDto)
                .toList();
    }

    /** Presigned URL of the signed copy if it exists, otherwise of the PDF for signing. */
    @Transactional(readOnly = true)
    public String getContractPdfUrl(UUID orderId, UUID userId, UUID contractId) {
        findOrderAndCheckAccess(orderId, userId);
        Contract contract = findContract(orderId, contractId);

        if (contract.getStatus() == ContractStatus.PENDING_FILLING) {
            throw new BusinessException(
                    ErrorCode.CONTRACT_NOT_FOUND, "PDF is available after both parties have approved the contract");
        }
        if (contract.getSignedPdfKey() != null) {
            return contractPdfService.presignedUrl(contract.getSignedPdfKey());
        }
        if (contract.getPdfKey() == null || contract.getStatus() == ContractStatus.READY_FOR_GENERATION) {
            throw new BusinessException(
                    ErrorCode.CONTRACT_PDF_GENERATING, "PDF is being generated. Please retry in a few seconds.");
        }
        return contractPdfService.presignedUrl(contract.getPdfKey());
    }

    // ── Helpers ─────────────────────────────────────────────────

    private Contract findContract(UUID orderId, UUID contractId) {
        return contractRepository
                .findByIdAndOrderId(contractId, orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CONTRACT_NOT_FOUND));
    }

    private Order findOrderAndCheckAccess(UUID orderId, UUID userId) {
        Order order = orderRepository
                .findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
        orderAccessChecker.checkAccess(order, userId);
        return order;
    }

    private static String workDescription(Order order) {
        String description = order.getDescription();
        return description == null || description.isBlank() ? order.getTitle() : order.getTitle() + ". " + description;
    }

    // ── Mapper ──────────────────────────────────────────────────

    public static ContractDto toDto(Contract c) {
        return new ContractDto(
                c.getId(),
                c.getOrder().getId(),
                c.getNumber(),
                c.getRevision(),
                c.getCustomerFullName(),
                c.getCustomerIin(),
                c.getCustomerPhone(),
                c.getCustomerAddress(),
                c.getBrigadeFullName(),
                c.getBrigadeIin(),
                c.getBrigadePhone(),
                c.getBrigadeCompanyName(),
                c.getWorkDescription(),
                c.getWorkAddress(),
                c.getWorkCity(),
                c.getTotalAmount(),
                c.getStartDate(),
                c.getEndDate(),
                c.getWarrantyMonths(),
                c.getPenaltyPercent(),
                c.getSpecialConditions(),
                c.getStatus(),
                c.isCustomerReady(),
                c.isBrigadierReady(),
                c.getPdfRevision(),
                c.getPdfSha256(),
                c.getSignedPdfKey() != null,
                c.getCustomerSignedAt(),
                c.getBrigadeSignedAt(),
                c.getCreatedAt());
    }
}
