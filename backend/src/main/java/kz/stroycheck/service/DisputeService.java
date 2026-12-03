package kz.stroycheck.service;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.dto.*;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.DisputeMessageRepository;
import kz.stroycheck.repository.DisputeRepository;
import kz.stroycheck.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for managing disputes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DisputeService {

    /** Parties negotiate for 48 hours, then the dispute goes to a moderator (TZ-2). */
    public static final java.time.Duration NEGOTIATION_PERIOD = java.time.Duration.ofHours(48);

    public static final java.util.Set<DisputeStatus> NEGOTIATION_STATUSES =
            java.util.EnumSet.of(DisputeStatus.OPEN, DisputeStatus.NEGOTIATING);

    private final DisputeRepository disputeRepository;
    private final DisputeMessageRepository disputeMessageRepository;
    private final UserRepository userRepository;
    private final MilestoneService milestoneService;
    private final StagePaymentService stagePaymentService;
    private final MilestoneEventService eventService;
    private final NotificationService notificationService;
    private final java.time.Clock clock;
    private final kz.stroycheck.security.OrderAccessChecker orderAccessChecker;

    @Transactional(readOnly = true)
    public DisputeDto getDispute(UUID disputeId, UUID userId, String userRole) {
        Dispute d = findDispute(disputeId);
        checkAccess(d, userId, userRole);
        return toDto(d);
    }

    @Transactional(readOnly = true)
    public PageResponse<DisputeDto> listDisputes(UUID userId, String userRole, int page, int size) {
        PageRequest pageRequest =
                kz.stroycheck.util.PageUtils.createPageRequest(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Dispute> disputes;

        if ("ADMIN".equals(userRole)) {
            disputes = disputeRepository.findAll(pageRequest);
        } else if ("BRIGADE".equals(userRole)) {
            disputes = disputeRepository.findByOrderBrigadeId(userId, pageRequest);
        } else {
            disputes = disputeRepository.findByOrderCustomerId(userId, pageRequest);
        }

        List<DisputeDto> items = disputes.getContent().stream().map(this::toDto).toList();

        return PageResponse.of(items, disputes.getTotalElements(), page, size);
    }

    @Transactional
    public DisputeMessageDto sendMessage(UUID disputeId, UUID userId, String userRole, SendMessageRequest request) {
        Dispute d = findDispute(disputeId);
        checkAccess(d, userId, userRole);

        if (d.getStatus() == DisputeStatus.RESOLVED || d.getStatus() == DisputeStatus.CLOSED) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "Cannot send messages to a closed dispute");
        }

        User sender = userRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));

        DisputeMessage msg = DisputeMessage.builder()
                .dispute(d)
                .sender(sender)
                .content(request.message())
                .attachmentUrls(request.attachmentUrls() != null ? request.attachmentUrls() : Collections.emptyList())
                .build();

        msg = disputeMessageRepository.save(msg);
        d.getMessages().add(msg);

        if ("ADMIN".equals(userRole) && NEGOTIATION_STATUSES.contains(d.getStatus())) {
            d.setStatus(DisputeStatus.MODERATING);
            disputeRepository.save(d);
        }

        log.info("Message sent to dispute {}: by {}", disputeId, userId);
        return toMessageDto(msg);
    }

    /**
     * Moves a dispute whose 48-hour negotiation window has passed to the moderator and tells both parties.
     * Re-checks the state inside the transaction, so a dispute resolved meanwhile is left alone.
     *
     * @return true if the dispute was escalated
     */
    @Transactional
    public boolean escalateToModerator(UUID disputeId) {
        Dispute d = disputeRepository.findById(disputeId).orElse(null);
        if (d == null || !NEGOTIATION_STATUSES.contains(d.getStatus())) {
            return false;
        }
        OffsetDateTime cutoff = OffsetDateTime.now(clock).minus(NEGOTIATION_PERIOD);
        if (d.getCreatedAt() == null || d.getCreatedAt().isAfter(cutoff)) {
            return false;
        }
        d.setStatus(DisputeStatus.MODERATING);
        disputeRepository.save(d);

        String text = "Стороны не договорились за 48 часов — спор передан модератору. Решение придёт уведомлением.";
        String link = "/disputes/" + d.getId();
        notificationService.send(
                d.getOrder().getCustomer().getId(), NotificationState.DISPUTE, "Спор у модератора", text, link);
        if (d.getOrder().getBrigade() != null) {
            notificationService.send(
                    d.getOrder().getBrigade().getId(), NotificationState.DISPUTE, "Спор у модератора", text, link);
        }
        log.info("Dispute escalated to moderator: id={}", disputeId);
        return true;
    }

    /**
     * Admin decision (TZ-2, p. 3). The justification is mandatory, shown to both parties and journaled.
     * <ul>
     *   <li>PAYMENT: {@code confirmMilestone} = money received → payment CONFIRMED, otherwise DUE again.</li>
     *   <li>MILESTONE: ACCEPTED → CONFIRMED; PARTIAL → stage payment lowered, then CONFIRMED;
     *       REWORK_REQUIRED → REWORK with a deadline.</li>
     * </ul>
     */
    @Transactional
    public DisputeDto resolveDispute(UUID disputeId, UUID adminUserId, ResolveDisputeRequest request) {
        Dispute d = findDispute(disputeId);

        if (d.getStatus() == DisputeStatus.RESOLVED || d.getStatus() == DisputeStatus.CLOSED) {
            throw new BusinessException(ErrorCode.DISPUTE_ALREADY_RESOLVED);
        }
        String notes = request.resolutionNotes() == null
                ? ""
                : request.resolutionNotes().trim();
        if (notes.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.DISPUTE_OUTCOME_INVALID, "A justification of the decision is required");
        }

        Milestone milestone = d.getMilestone();
        DisputeOutcome outcome;
        if (d.getType() == DisputeType.PAYMENT) {
            outcome =
                    request.confirmMilestone() ? DisputeOutcome.PAYMENT_RECEIVED : DisputeOutcome.PAYMENT_NOT_RECEIVED;
            stagePaymentService.resolveDispute(milestone.getId(), request.confirmMilestone(), adminUserId);
        } else {
            outcome = request.outcome() != null
                    ? request.outcome()
                    : (request.confirmMilestone() ? DisputeOutcome.ACCEPTED : null);
            if (outcome == null) {
                throw new BusinessException(
                        ErrorCode.DISPUTE_OUTCOME_INVALID, "Outcome is required: ACCEPTED, PARTIAL or REWORK_REQUIRED");
            }
            switch (outcome) {
                case ACCEPTED -> milestoneService.acceptAfterDispute(milestone, adminUserId);
                case PARTIAL -> {
                    // lower the amount first, so the "please pay" notification shows the new amount
                    stagePaymentService.changeAmount(milestone.getId(), request.partialAmount(), adminUserId);
                    d.setPartialAmount(request.partialAmount());
                    milestoneService.acceptAfterDispute(milestone, adminUserId);
                }
                case REWORK_REQUIRED -> {
                    OffsetDateTime dueAt = request.reworkDueAt();
                    if (dueAt == null || !dueAt.isAfter(OffsetDateTime.now(clock))) {
                        throw new BusinessException(
                                ErrorCode.DISPUTE_OUTCOME_INVALID, "REWORK_REQUIRED needs a deadline in the future");
                    }
                    d.setReworkDueAt(dueAt);
                    milestoneService.requireReworkAfterDispute(milestone, dueAt, adminUserId);
                }
                default -> throw new BusinessException(
                        ErrorCode.DISPUTE_OUTCOME_INVALID, outcome + " is not valid for a milestone dispute");
            }
        }

        d.setStatus(DisputeStatus.RESOLVED);
        d.setOutcome(outcome);
        d.setResolutionNotes(notes);
        d.setResolvedBy(adminUserId);
        d.setResolvedAt(OffsetDateTime.now(clock));
        d = disputeRepository.save(d);

        eventService.record(
                milestone.getId(),
                adminUserId,
                MilestoneEventType.DISPUTE_RESOLVED,
                "disputeId",
                d.getId(),
                "outcome",
                outcome,
                "justification",
                notes,
                "partialAmount",
                d.getPartialAmount(),
                "reworkDueAt",
                d.getReworkDueAt());

        String text = "Решение по спору (этап «" + milestone.getTitle() + "»): " + outcomeLabel(outcome)
                + ". Обоснование: " + notes;
        String link = "/orders/" + d.getOrder().getId() + "/milestones/" + milestone.getId();
        notificationService.send(
                d.getOrder().getCustomer().getId(), NotificationState.DISPUTE, "Спор решён", text, link);
        if (d.getOrder().getBrigade() != null) {
            notificationService.send(
                    d.getOrder().getBrigade().getId(), NotificationState.DISPUTE, "Спор решён", text, link);
        }

        log.info("Dispute resolved: id={}, outcome={} by admin={}", disputeId, outcome, adminUserId);
        return toDto(d);
    }

    private static String outcomeLabel(DisputeOutcome outcome) {
        return switch (outcome) {
            case ACCEPTED -> "этап принят";
            case PARTIAL -> "этап принят с уменьшенной суммой";
            case REWORK_REQUIRED -> "требуется доработка";
            case PAYMENT_RECEIVED -> "оплата получена";
            case PAYMENT_NOT_RECEIVED -> "оплаты не было";
        };
    }

    // ── Helpers ──────────────────────────────────────────────

    private Dispute findDispute(UUID disputeId) {
        return disputeRepository
                .findById(disputeId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DISPUTE_NOT_FOUND));
    }

    private void checkAccess(Dispute d, UUID userId, String role) {
        if ("ADMIN".equals(role)) return;
        try {
            orderAccessChecker.checkAccess(d.getOrder(), userId);
        } catch (ForbiddenException e) {
            throw new ForbiddenException("You do not have access to this dispute");
        }
    }

    private DisputeDto toDto(Dispute d) {
        List<DisputeMessageDto> msgs = d.getMessages() != null
                ? d.getMessages().stream().map(this::toMessageDto).toList()
                : Collections.emptyList();

        return new DisputeDto(
                d.getId(),
                d.getOrder().getId(),
                d.getMilestone().getId(),
                d.getType(),
                d.getRaisedBy().getId(),
                d.getRaisedBy().getFullName(),
                d.getDescription(),
                d.getEvidenceUrls(),
                d.getStatus(),
                d.getResolutionNotes(),
                d.getResolvedAt(),
                d.getCreatedAt(),
                msgs,
                d.getOutcome(),
                d.getPartialAmount(),
                d.getReworkDueAt(),
                d.getCriteria() != null
                        ? d.getCriteria().stream().map(c -> c.getId()).toList()
                        : List.of());
    }

    private DisputeMessageDto toMessageDto(DisputeMessage m) {
        return new DisputeMessageDto(
                m.getId(),
                m.getDispute().getId(),
                m.getSender().getId(),
                m.getSender().getFullName(),
                m.getContent(),
                m.getAttachmentUrls(),
                m.getCreatedAt());
    }
}
