package kz.stroycheck.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.dto.CriteriaTemplateDto;
import kz.stroycheck.dto.CriterionDto;
import kz.stroycheck.dto.CriterionProposalRequest;
import kz.stroycheck.dto.CriterionRequest;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.repository.MilestoneCriterionRepository;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.security.OrderAccessChecker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Acceptance criteria of milestones (TZ-2, p. 1).
 * <ul>
 *   <li>The customer defines criteria (at least one per milestone).</li>
 *   <li>The brigade proposes changes or new criteria; the customer accepts or rejects them.</li>
 *   <li>The contract cannot be generated while a milestone has no criteria; the criteria are printed into the
 *       PDF. A change after both parties approved the contract returns it to negotiation (TZ-3).</li>
 *   <li>Once the contract is FULLY_SIGNED the criteria are frozen.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CriteriaService {

    /** Contract states in which a PDF already exists: a criteria change regenerates it and resets signatures. */
    private static final List<ContractStatus> GENERATED = List.of(
            ContractStatus.READY_FOR_GENERATION,
            ContractStatus.PENDING_SIGN,
            ContractStatus.CUSTOMER_SIGNED,
            ContractStatus.BRIGADE_SIGNED);

    private final MilestoneCriterionRepository criterionRepository;
    private final MilestoneRepository milestoneRepository;
    private final ContractRepository contractRepository;
    private final OrderAccessChecker orderAccessChecker;
    private final NotificationService notificationService;
    private final ContractHistoryService historyService;

    // ── Queries ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<CriterionDto> getCriteria(UUID orderId, UUID milestoneId, UUID userId) {
        Milestone m = findMilestone(orderId, milestoneId);
        orderAccessChecker.checkAccess(m.getOrder(), userId);
        return criterionRepository.findByMilestoneIdOrderBySortOrderAsc(milestoneId).stream()
                .map(CriteriaService::toDto)
                .toList();
    }

    /** Ready-made criteria for typical works. Texts must be agreed with a foreman before launch. */
    public List<CriteriaTemplateDto> getTemplates() {
        return TEMPLATES;
    }

    // ── Customer: define criteria ─────────────────────────────────────────

    /** Creates criteria for freshly created milestones (part of {@code MilestoneService.createMilestones}). */
    @Transactional
    public void createInitial(Milestone milestone, List<CriterionRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            return;
        }
        List<MilestoneCriterion> criteria = new ArrayList<>();
        for (int i = 0; i < requests.size(); i++) {
            criteria.add(newCriterion(milestone, requests.get(i), i));
        }
        criterionRepository.saveAll(criteria);
        milestone.getCriteria().addAll(criteria);
    }

    /** Replaces all criteria of a milestone (customer). */
    @Transactional
    public List<CriterionDto> replaceCriteria(
            UUID orderId, UUID milestoneId, UUID customerId, List<CriterionRequest> requests) {
        Milestone m = findMilestone(orderId, milestoneId);
        Order order = m.getOrder();
        requireCustomer(order, customerId);
        requireEditable(m);
        if (requests == null || requests.isEmpty()) {
            throw new BusinessException(ErrorCode.CRITERIA_MISSING, "At least one acceptance criterion is required");
        }

        m.getCriteria().clear();
        criterionRepository.flush();
        List<MilestoneCriterion> created = new ArrayList<>();
        for (int i = 0; i < requests.size(); i++) {
            MilestoneCriterion c = newCriterion(m, requests.get(i), i);
            m.getCriteria().add(c);
            created.add(c);
        }
        milestoneRepository.save(m);
        onCriteriaChanged(order, m.getTitle());
        return created.stream().map(CriteriaService::toDto).toList();
    }

    // ── Brigade: proposals ────────────────────────────────────────────────

    @Transactional
    public CriterionDto propose(UUID orderId, UUID milestoneId, UUID brigadeId, CriterionProposalRequest request) {
        Milestone m = findMilestone(orderId, milestoneId);
        Order order = m.getOrder();
        orderAccessChecker.checkAccess(order, brigadeId);
        if (order.getBrigade() == null || !order.getBrigade().getId().equals(brigadeId)) {
            throw new ForbiddenException("Only the assigned brigade can propose criteria changes");
        }
        requireEditable(m);

        MilestoneCriterion c;
        if (request.criterionId() != null) {
            c = findCriterion(m, request.criterionId());
            c.setProposedText(request.text().trim());
            c.setProposedPhotoRequired(request.photoRequired() != null ? request.photoRequired() : c.isPhotoRequired());
        } else {
            c = MilestoneCriterion.builder()
                    .milestone(m)
                    .text(request.text().trim())
                    .photoRequired(Boolean.TRUE.equals(request.photoRequired()))
                    .sortOrder(m.getCriteria().size())
                    .state(CriterionState.PROPOSED)
                    .build();
            m.getCriteria().add(c);
        }
        c = criterionRepository.save(c);

        notificationService.send(
                order.getCustomer().getId(),
                NotificationState.MILESTONE,
                "Бригада предлагает изменить критерии",
                "Бригада предложила правку критериев приёмки этапа «" + m.getTitle() + "». Примите или отклоните её.",
                "/orders/" + order.getId() + "/milestones/" + m.getId());
        return toDto(c);
    }

    @Transactional
    public CriterionDto acceptProposal(UUID orderId, UUID milestoneId, UUID criterionId, UUID customerId) {
        Milestone m = findMilestone(orderId, milestoneId);
        requireCustomer(m.getOrder(), customerId);
        requireEditable(m);
        MilestoneCriterion c = findCriterion(m, criterionId);
        if (!c.hasProposal()) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "There is no proposal for this criterion");
        }
        if (c.getState() == CriterionState.PROPOSED) {
            c.setState(CriterionState.ACTIVE);
        } else {
            c.setText(c.getProposedText());
            c.setPhotoRequired(Boolean.TRUE.equals(c.getProposedPhotoRequired()));
            c.setProposedText(null);
            c.setProposedPhotoRequired(null);
        }
        c = criterionRepository.save(c);
        onCriteriaChanged(m.getOrder(), m.getTitle());
        notifyBrigade(m, "Заказчик принял вашу правку критериев этапа «" + m.getTitle() + "».");
        return toDto(c);
    }

    @Transactional
    public void rejectProposal(UUID orderId, UUID milestoneId, UUID criterionId, UUID customerId) {
        Milestone m = findMilestone(orderId, milestoneId);
        requireCustomer(m.getOrder(), customerId);
        MilestoneCriterion c = findCriterion(m, criterionId);
        if (!c.hasProposal()) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "There is no proposal for this criterion");
        }
        if (c.getState() == CriterionState.PROPOSED) {
            m.getCriteria().remove(c);
            criterionRepository.delete(c);
        } else {
            c.setProposedText(null);
            c.setProposedPhotoRequired(null);
            criterionRepository.save(c);
        }
        notifyBrigade(m, "Заказчик отклонил вашу правку критериев этапа «" + m.getTitle() + "».");
    }

    // ── Contract integration ──────────────────────────────────────────────

    /** Throws if some milestone of the order has no ACTIVE criterion (contract generation is blocked). */
    @Transactional(readOnly = true)
    public void requireCriteriaForContract(UUID orderId) {
        if (milestoneRepository.countByOrderId(orderId) == 0) {
            throw new BusinessException(ErrorCode.CRITERIA_MISSING, "The order has no milestones");
        }
        List<String> missing = criterionRepository.findMilestonesWithoutCriteria(orderId);
        if (!missing.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.CRITERIA_MISSING,
                    "Acceptance criteria are missing for milestones: " + String.join(", ", missing));
        }
    }

    /** ACTIVE criteria of the order, for the contract PDF (milestone is fetched). */
    @Transactional(readOnly = true)
    public List<MilestoneCriterion> getActiveCriteriaForOrder(UUID orderId) {
        return criterionRepository.findByOrderIdAndState(orderId, CriterionState.ACTIVE);
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    /**
     * Criteria are part of the contract. A change after both parties approved it returns the contract to
     * negotiation (TZ-3, K-11): approvals and signatures are reset, both parties approve the new version again.
     * During negotiation the change only resets the approvals.
     */
    private void onCriteriaChanged(Order order, String milestoneTitle) {
        Optional<Contract> active = contractRepository.findFirstByOrderIdAndStatusNotOrderByCreatedAtDesc(
                order.getId(), ContractStatus.CANCELLED);
        if (active.isEmpty() || active.get().getStatus() == ContractStatus.FULLY_SIGNED) {
            return;
        }
        Contract contract = active.get();
        String reason = "Изменились критерии приёмки этапа «" + milestoneTitle + "»";
        if (GENERATED.contains(contract.getStatus())) {
            contract.returnToNegotiation();
        } else if (contract.isCustomerReady() || contract.isBrigadierReady()) {
            contract.setRevision(contract.getRevision() + 1);
            contract.setCustomerReady(false);
            contract.setBrigadierReady(false);
        } else {
            return;
        }
        contractRepository.save(contract);
        historyService.reopened(contract, null, reason);
        log.info(
                "Criteria changed for order {}: contract {} is back to negotiation, revision {}",
                order.getId(),
                contract.getId(),
                contract.getRevision());

        String text = reason + ". Договор вернулся на согласование: проверьте и согласуйте его ещё раз.";
        notificationService.send(
                order.getCustomer().getId(),
                NotificationState.ORDER,
                "Договор обновлён",
                text,
                "/orders/" + order.getId() + "/contract");
        if (order.getBrigade() != null) {
            notificationService.send(
                    order.getBrigade().getId(),
                    NotificationState.ORDER,
                    "Договор обновлён",
                    text,
                    "/orders/" + order.getId() + "/contract");
        }
    }

    /** Criteria can be edited only before the contract is fully signed and before work starts. */
    private void requireEditable(Milestone m) {
        boolean signed = contractRepository
                .findFirstByOrderIdAndStatusNotOrderByCreatedAtDesc(m.getOrder().getId(), ContractStatus.CANCELLED)
                .map(c -> c.getStatus() == ContractStatus.FULLY_SIGNED)
                .orElse(false);
        if (signed || m.getStatus() != MilestoneStatus.PENDING || !m.getMedia().isEmpty()) {
            throw new BusinessException(ErrorCode.CRITERIA_FROZEN);
        }
    }

    private void requireCustomer(Order order, UUID userId) {
        orderAccessChecker.checkAccess(order, userId);
        if (!order.getCustomer().getId().equals(userId)) {
            throw new ForbiddenException("Only the customer can change acceptance criteria");
        }
    }

    private void notifyBrigade(Milestone m, String body) {
        if (m.getOrder().getBrigade() != null) {
            notificationService.send(
                    m.getOrder().getBrigade().getId(),
                    NotificationState.MILESTONE,
                    "Критерии приёмки",
                    body,
                    "/orders/" + m.getOrder().getId() + "/milestones/" + m.getId());
        }
    }

    private Milestone findMilestone(UUID orderId, UUID milestoneId) {
        Milestone m = milestoneRepository
                .findById(milestoneId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.MILESTONE_NOT_FOUND));
        if (!m.getOrder().getId().equals(orderId)) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "Milestone does not belong to this order");
        }
        return m;
    }

    private static MilestoneCriterion findCriterion(Milestone m, UUID criterionId) {
        return m.getCriteria().stream()
                .filter(c -> c.getId().equals(criterionId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CRITERION_NOT_FOUND));
    }

    private static MilestoneCriterion newCriterion(Milestone m, CriterionRequest r, int index) {
        return MilestoneCriterion.builder()
                .milestone(m)
                .text(r.text().trim())
                .photoRequired(r.photoRequired())
                .sortOrder(index)
                .state(CriterionState.ACTIVE)
                .result(CriterionResult.PENDING)
                .build();
    }

    public static CriterionDto toDto(MilestoneCriterion c) {
        return new CriterionDto(
                c.getId(),
                c.getMilestone().getId(),
                c.getText(),
                c.isPhotoRequired(),
                c.getResult(),
                c.getComment(),
                c.getSortOrder(),
                c.getState(),
                c.getProposedText(),
                c.getProposedPhotoRequired());
    }

    // Draft texts: to be agreed with a foreman before launch (organisational task).
    private static final List<CriteriaTemplateDto> TEMPLATES = List.of(
            new CriteriaTemplateDto(
                    "SCREED",
                    "Стяжка пола",
                    List.of(
                            new CriterionRequest("Перепад по уровню не более 2 мм на 2 м (проверка правилом)", true),
                            new CriterionRequest("Нет трещин и отслоений, при простукивании нет пустот", true),
                            new CriterionRequest("Толщина стяжки соответствует договору", false),
                            new CriterionRequest("Демпферная лента по периметру установлена", true))),
            new CriteriaTemplateDto(
                    "TILE",
                    "Укладка плитки",
                    List.of(
                            new CriterionRequest("Швы ровные, одинаковой ширины, затёрты", true),
                            new CriterionRequest("Перепад между соседними плитками не более 1 мм", true),
                            new CriterionRequest("При простукивании нет пустот под плиткой", false),
                            new CriterionRequest("Подрезка аккуратная, без сколов на видимых местах", true))),
            new CriteriaTemplateDto(
                    "ELECTRIC",
                    "Электромонтаж",
                    List.of(
                            new CriterionRequest("Все розетки и выключатели работают", true),
                            new CriterionRequest("Автоматы в щитке подписаны по группам", true),
                            new CriterionRequest("Сечение кабеля соответствует нагрузке по договору", false),
                            new CriterionRequest("Есть заземление в розетках санузла и кухни", false))));
}
