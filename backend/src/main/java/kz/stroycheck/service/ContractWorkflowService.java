package kz.stroycheck.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import kz.stroycheck.dto.ContractDto;
import kz.stroycheck.dto.UpdateContractRequest;
import kz.stroycheck.entity.Contract;
import kz.stroycheck.entity.ContractParty;
import kz.stroycheck.entity.ContractStatus;
import kz.stroycheck.entity.NotificationState;
import kz.stroycheck.entity.Order;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.kafka.event.ContractPdfEvent;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.security.OrderAccessChecker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Contract negotiation (TZ-3, section 4).
 * <ul>
 *   <li>Both parties edit a shared draft. Customer fields belong to the customer, brigade fields to the brigade,
 *       terms to both. Every real change increments the revision and resets both approvals.</li>
 *   <li>A party approves the revision it has seen. When both approved the same revision, the PDF is generated.</li>
 *   <li>Until the contract is fully signed, either party can return it to negotiation with a reason.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContractWorkflowService {

    static final BigDecimal MAX_PENALTY_PERCENT = new BigDecimal("5.00");

    private final ContractRepository contractRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final OrderAccessChecker orderAccessChecker;
    private final CriteriaService criteriaService;
    private final ContractHistoryService historyService;
    private final NotificationService notificationService;

    /** Human-readable field names for notifications and the PDF history. */
    static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("customerFullName", "ФИО заказчика"),
            Map.entry("customerIin", "ИИН заказчика"),
            Map.entry("customerAddress", "адрес заказчика"),
            Map.entry("brigadeFullName", "ФИО подрядчика"),
            Map.entry("brigadeIin", "ИИН подрядчика"),
            Map.entry("brigadeCompanyName", "название компании"),
            Map.entry("workDescription", "описание работ"),
            Map.entry("workAddress", "адрес объекта"),
            Map.entry("workCity", "город"),
            Map.entry("startDate", "дата начала"),
            Map.entry("endDate", "дата окончания"),
            Map.entry("warrantyMonths", "гарантия"),
            Map.entry("penaltyPercent", "неустойка"),
            Map.entry("specialConditions", "особые условия"));

    // ── Edit ────────────────────────────────────────────────────

    @Transactional
    public ContractDto update(UUID orderId, UUID contractId, UUID userId, UpdateContractRequest r) {
        Contract contract = lockContract(orderId, contractId);
        ContractParty party = requireParty(contract, userId);

        if (contract.getStatus() == ContractStatus.FULLY_SIGNED) {
            throw new BusinessException(ErrorCode.CONTRACT_ALREADY_SIGNED);
        }
        if (contract.getStatus() != ContractStatus.PENDING_FILLING) {
            throw new BusinessException(
                    ErrorCode.CONTRACT_NOT_EDITABLE, "Return the contract to negotiation before changing it");
        }
        if (!Objects.equals(r.baseRevision(), contract.getRevision())) {
            throw new BusinessException(
                    ErrorCode.CONTRACT_REVISION_CONFLICT,
                    "The contract was changed by the other party (revision " + contract.getRevision()
                            + "), reload it and check the changes");
        }

        boolean customer = party == ContractParty.CUSTOMER;
        boolean brigade = party == ContractParty.BRIGADE;
        List<Map<String, String>> changes = new ArrayList<>();

        text(
                changes,
                "customerFullName",
                customer,
                r.customerFullName(),
                contract::getCustomerFullName,
                contract::setCustomerFullName);
        text(changes, "customerIin", customer, r.customerIin(), contract::getCustomerIin, contract::setCustomerIin);
        text(
                changes,
                "customerAddress",
                customer,
                r.customerAddress(),
                contract::getCustomerAddress,
                contract::setCustomerAddress);

        text(
                changes,
                "brigadeFullName",
                brigade,
                r.brigadeFullName(),
                contract::getBrigadeFullName,
                contract::setBrigadeFullName);
        text(changes, "brigadeIin", brigade, r.brigadeIin(), contract::getBrigadeIin, contract::setBrigadeIin);
        text(
                changes,
                "brigadeCompanyName",
                brigade,
                r.brigadeCompanyName(),
                contract::getBrigadeCompanyName,
                contract::setBrigadeCompanyName);

        text(
                changes,
                "workDescription",
                true,
                r.workDescription(),
                contract::getWorkDescription,
                contract::setWorkDescription);
        text(changes, "workAddress", true, r.workAddress(), contract::getWorkAddress, contract::setWorkAddress);
        text(changes, "workCity", true, r.workCity(), contract::getWorkCity, contract::setWorkCity);
        value(changes, "startDate", r.startDate(), contract::getStartDate, contract::setStartDate);
        value(changes, "endDate", r.endDate(), contract::getEndDate, contract::setEndDate);
        value(changes, "warrantyMonths", r.warrantyMonths(), contract::getWarrantyMonths, contract::setWarrantyMonths);
        if (r.penaltyPercent() != null
                && (contract.getPenaltyPercent() == null
                        || r.penaltyPercent().compareTo(contract.getPenaltyPercent()) != 0)) {
            changes.add(change("penaltyPercent", contract.getPenaltyPercent(), r.penaltyPercent()));
            contract.setPenaltyPercent(r.penaltyPercent());
        }
        text(
                changes,
                "specialConditions",
                true,
                r.specialConditions(),
                contract::getSpecialConditions,
                contract::setSpecialConditions);

        if (contract.getStartDate() != null
                && contract.getEndDate() != null
                && contract.getEndDate().isBefore(contract.getStartDate())) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "End date must be after start date");
        }

        if (changes.isEmpty()) {
            return ContractService.toDto(contract); // nothing changed: same revision, approvals stay
        }

        contract.setRevision(contract.getRevision() + 1);
        contract.setCustomerReady(false);
        contract.setBrigadierReady(false);
        contract = contractRepository.save(contract);
        String comment = blankToNull(r.comment());
        historyService.edited(contract, userId, changes, comment);

        String fields = changes.stream()
                .map(c -> FIELD_LABELS.getOrDefault(c.get("field"), c.get("field")))
                .collect(Collectors.joining(", "));
        notifyOther(
                contract,
                party,
                "Договор изменён",
                (customer ? "Заказчик" : "Бригада") + " изменил(а) договор " + contract.getNumber() + ": " + fields
                        + (comment != null ? ". Комментарий: " + comment : "")
                        + ". Проверьте и согласуйте новую версию.");

        log.info(
                "Contract {} edited by {} ({} fields), revision {}",
                contract.getId(),
                party,
                changes.size(),
                contract.getRevision());
        return ContractService.toDto(contract);
    }

    // ── Approve ─────────────────────────────────────────────────

    @Transactional
    public ContractDto approve(UUID orderId, UUID contractId, UUID userId, int revision) {
        Contract contract = lockContract(orderId, contractId);
        ContractParty party = requireParty(contract, userId);

        if (contract.getStatus() == ContractStatus.FULLY_SIGNED) {
            throw new BusinessException(ErrorCode.CONTRACT_ALREADY_SIGNED);
        }
        if (contract.getStatus() != ContractStatus.PENDING_FILLING) {
            throw new BusinessException(
                    ErrorCode.CONTRACT_NOT_EDITABLE, "The contract is already approved by both parties");
        }
        if (revision != contract.getRevision()) {
            throw new BusinessException(
                    ErrorCode.CONTRACT_REVISION_CONFLICT,
                    "The contract was changed (revision " + contract.getRevision() + "), check the changes first");
        }
        requireComplete(contract, party);

        // the phone used for signing is the account phone (TZ-3, K-3)
        if (party == ContractParty.CUSTOMER) {
            if (contract.isCustomerReady()) {
                return ContractService.toDto(contract);
            }
            contract.setCustomerPhone(contract.getOrder().getCustomer().getPhone());
            contract.setCustomerReady(true);
        } else {
            if (contract.isBrigadierReady()) {
                return ContractService.toDto(contract);
            }
            contract.setBrigadePhone(contract.getOrder().getBrigade().getPhone());
            contract.setBrigadierReady(true);
        }
        historyService.approved(contract, userId);

        if (contract.isCustomerReady() && contract.isBrigadierReady()) {
            // TZ-2: every milestone needs acceptance criteria, they are printed into the PDF
            criteriaService.requireCriteriaForContract(contract.getOrder().getId());
            contract.setStatus(ContractStatus.READY_FOR_GENERATION);
            contract = contractRepository.save(contract);
            eventPublisher.publishEvent(new ContractPdfEvent(contract.getId()));
            notifyBoth(
                    contract,
                    "Договор согласован",
                    "Обе стороны согласовали договор " + contract.getNumber()
                            + ". PDF формируется, после этого его можно подписать.");
            log.info(
                    "Contract {} approved by both parties at revision {}, generating PDF",
                    contract.getId(),
                    contract.getRevision());
        } else {
            contract = contractRepository.save(contract);
            notifyOther(
                    contract,
                    party,
                    "Договор согласован другой стороной",
                    (party == ContractParty.CUSTOMER ? "Заказчик" : "Бригада") + " согласовал(а) договор "
                            + contract.getNumber() + ". Проверьте его и согласуйте или предложите правки.");
        }
        return ContractService.toDto(contract);
    }

    // ── Reopen ──────────────────────────────────────────────────

    @Transactional
    public ContractDto reopen(UUID orderId, UUID contractId, UUID userId, String reason) {
        Contract contract = lockContract(orderId, contractId);
        ContractParty party = requireParty(contract, userId);

        if (contract.getStatus() == ContractStatus.FULLY_SIGNED) {
            throw new BusinessException(
                    ErrorCode.CONTRACT_ALREADY_SIGNED,
                    "A fully signed contract can be changed only by an additional agreement");
        }
        if (!contract.isReopenable()) {
            throw new BusinessException(ErrorCode.CONTRACT_NOT_EDITABLE, "The contract is already being negotiated");
        }

        contract.returnToNegotiation();
        contract = contractRepository.save(contract);
        historyService.reopened(contract, userId, reason.trim());
        notifyOther(
                contract,
                party,
                "Договор возвращён на доработку",
                (party == ContractParty.CUSTOMER ? "Заказчик" : "Бригада") + " вернул(а) договор "
                        + contract.getNumber() + " на доработку. Причина: " + reason.trim()
                        + ". Подписи сброшены.");
        log.info(
                "Contract {} returned to negotiation by {}, revision {}",
                contract.getId(),
                party,
                contract.getRevision());
        return ContractService.toDto(contract);
    }

    // ── Helpers ─────────────────────────────────────────────────

    private Contract lockContract(UUID orderId, UUID contractId) {
        Contract contract = contractRepository
                .findByIdWithLock(contractId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CONTRACT_NOT_FOUND));
        if (!contract.getOrder().getId().equals(orderId)) {
            throw new ResourceNotFoundException(ErrorCode.CONTRACT_NOT_FOUND);
        }
        return contract;
    }

    /** Only the customer and the brigade of the order take part in negotiation (admins only read). */
    private ContractParty requireParty(Contract contract, UUID userId) {
        orderAccessChecker.checkAccess(contract.getOrder(), userId);
        ContractParty party = ContractHistoryService.partyOf(contract, userId);
        if (party == null || party == ContractParty.SYSTEM) {
            throw new ForbiddenException("Only the parties of the contract can change it");
        }
        return party;
    }

    private static void requireComplete(Contract c, ContractParty party) {
        List<String> missing = new ArrayList<>();
        if (party == ContractParty.CUSTOMER) {
            if (isBlank(c.getCustomerFullName())) missing.add("customerFullName");
            if (!isIin(c.getCustomerIin())) missing.add("customerIin");
        } else {
            if (isBlank(c.getBrigadeFullName())) missing.add("brigadeFullName");
            if (!isIin(c.getBrigadeIin())) missing.add("brigadeIin");
        }
        if (isBlank(c.getWorkDescription())) missing.add("workDescription");
        if (isBlank(c.getWorkAddress())) missing.add("workAddress");
        if (isBlank(c.getWorkCity())) missing.add("workCity");
        if (c.getStartDate() == null) missing.add("startDate");
        if (c.getEndDate() == null) missing.add("endDate");
        if (c.getWarrantyMonths() == null || c.getWarrantyMonths() < 1 || c.getWarrantyMonths() > 120) {
            missing.add("warrantyMonths");
        }
        if (c.getPenaltyPercent() == null
                || c.getPenaltyPercent().signum() < 0
                || c.getPenaltyPercent().compareTo(MAX_PENALTY_PERCENT) > 0) {
            missing.add("penaltyPercent");
        }
        if (c.getTotalAmount() == null || c.getTotalAmount() <= 0) missing.add("totalAmount");
        if (!missing.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.CONTRACT_INCOMPLETE, "Fill in before approving: " + String.join(", ", missing));
        }
    }

    private static void text(
            List<Map<String, String>> changes,
            String field,
            boolean allowed,
            String newValue,
            Supplier<String> getter,
            Consumer<String> setter) {
        if (newValue == null) {
            return;
        }
        String normalized = blankToNull(newValue);
        if (Objects.equals(normalized, getter.get())) {
            return;
        }
        if (!allowed) {
            throw new ForbiddenException("You cannot change the field " + field + " of the other party");
        }
        changes.add(change(field, getter.get(), normalized));
        setter.accept(normalized);
    }

    private static <T> void value(
            List<Map<String, String>> changes, String field, T newValue, Supplier<T> getter, Consumer<T> setter) {
        if (newValue == null || Objects.equals(newValue, getter.get())) {
            return;
        }
        changes.add(change(field, getter.get(), newValue));
        setter.accept(newValue);
    }

    private static Map<String, String> change(String field, Object oldValue, Object newValue) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("field", field);
        m.put("oldValue", oldValue == null ? null : String.valueOf(oldValue));
        m.put("newValue", newValue == null ? null : String.valueOf(newValue));
        return m;
    }

    private void notifyOther(Contract contract, ContractParty author, String title, String body) {
        Order order = contract.getOrder();
        UUID recipient = author == ContractParty.CUSTOMER
                ? (order.getBrigade() != null ? order.getBrigade().getId() : null)
                : order.getCustomer().getId();
        if (recipient != null) {
            notificationService.send(recipient, NotificationState.ORDER, title, body, link(order));
        }
    }

    private void notifyBoth(Contract contract, String title, String body) {
        Order order = contract.getOrder();
        notificationService.send(order.getCustomer().getId(), NotificationState.ORDER, title, body, link(order));
        if (order.getBrigade() != null) {
            notificationService.send(order.getBrigade().getId(), NotificationState.ORDER, title, body, link(order));
        }
    }

    private static String link(Order order) {
        return "/orders/" + order.getId() + "/contract";
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static boolean isIin(String s) {
        return s != null && s.matches("\\d{12}");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
