package kz.stroycheck.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kz.stroycheck.dto.CreateSplitProposalRequest;
import kz.stroycheck.dto.RejectSplitProposalRequest;
import kz.stroycheck.dto.SplitProposalDto;
import kz.stroycheck.dto.SplitProposalItemRequest;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.MilestoneSplitProposal;
import kz.stroycheck.entity.NotificationState;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.SplitProposalStatus;
import kz.stroycheck.entity.User;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.MilestoneSplitProposalRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.OrderAccessChecker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Negotiation of the milestone split before the brigade accepts the order.
 * <p>
 * The customer sets the milestones and their amounts; while the order is {@code PENDING_BRIGADE} the brigade can
 * accept them, decline the order or propose other amounts / due dates for the same milestones. Accepting the
 * proposal is the agreement of both parties: the milestones get the proposed values and the order becomes
 * {@code ACTIVE} at once. Every change of the milestones bumps {@code orders.milestones_revision}, so neither the
 * brigade's acceptance nor a proposal can apply to milestones the other party has not seen.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MilestoneSplitService {

    private final OrderRepository orderRepository;
    private final MilestoneSplitProposalRepository proposalRepository;
    private final UserRepository userRepository;
    private final StagePaymentRepository stagePaymentRepository;
    private final MilestoneSplitPolicy splitPolicy;
    private final NotificationService notificationService;
    private final OrderAccessChecker orderAccessChecker;
    private final Clock clock;
    private final OrderResponseService orderResponseService;

    /** Brigade proposes another split. Replaces its previous pending proposal. */
    @Transactional
    public SplitProposalDto propose(UUID orderId, UUID brigadeUserId, CreateSplitProposalRequest request) {
        Order order = findOrder(orderId);
        if (order.getBrigade() == null || !order.getBrigade().getId().equals(brigadeUserId)) {
            throw new ForbiddenException("Access denied - you are not assigned to this order");
        }
        ensurePendingBrigade(order);
        ensureRevision(order, request.baseRevision());

        List<Milestone> milestones = order.getMilestones();
        Map<UUID, SplitProposalItemRequest> byMilestone = indexItems(milestones, request.items());

        List<Long> amounts = milestones.stream()
                .map(m -> byMilestone.get(m.getId()).amount())
                .toList();
        long sum = amounts.stream().mapToLong(Long::longValue).sum();
        if (sum != order.getTotalAmount()) {
            throw new BusinessException(
                    ErrorCode.ORDER_AMOUNT_MISMATCH,
                    "Milestone amounts add up to " + sum + ", the order amount is " + order.getTotalAmount());
        }

        boolean changed = milestones.stream().anyMatch(m -> {
            SplitProposalItemRequest item = byMilestone.get(m.getId());
            return !item.amount().equals(m.getAmount())
                    || (item.dueDate() != null && !item.dueDate().equals(m.getDueDate()));
        });
        if (!changed) {
            throw new BusinessException(ErrorCode.SPLIT_PROPOSAL_UNCHANGED);
        }

        splitPolicy.validate(milestones.stream().map(Milestone::getTitle).toList(), amounts, order.getTotalAmount());

        // Insert after the update: the partial unique index allows only one PENDING proposal per order
        proposalRepository
                .findFirstByOrderIdAndStatus(orderId, SplitProposalStatus.PENDING)
                .ifPresent(old -> {
                    close(old, SplitProposalStatus.WITHDRAWN);
                    proposalRepository.saveAndFlush(old);
                });

        User author = userRepository
                .findById(brigadeUserId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));

        MilestoneSplitProposal proposal = MilestoneSplitProposal.builder()
                .order(order)
                .author(author)
                .baseRevision(order.getMilestonesRevision())
                .comment(blankToNull(request.comment()))
                .items(milestones.stream()
                        .map(m -> snapshot(m, byMilestone.get(m.getId())))
                        .toList())
                .build();
        proposal = proposalRepository.save(proposal);

        log.info("Split proposal created: orderId={}, proposalId={}", orderId, proposal.getId());
        notificationService.send(
                order.getCustomer().getId(),
                NotificationState.ORDER,
                "Бригада предлагает другую разбивку оплаты",
                "Бригада предложила изменить суммы этапов заказа «" + order.getTitle()
                        + "». Примите или отклоните предложение.",
                "/orders/" + order.getId());

        return toDto(proposal, order);
    }

    /**
     * Customer accepts the proposal: milestones get the proposed amounts and due dates, the order becomes ACTIVE
     * (the brigade agreed to these values by proposing them).
     */
    @Transactional
    public SplitProposalDto accept(UUID orderId, UUID proposalId, UUID customerId) {
        Order order = findOrder(orderId);
        checkOwner(order, customerId);
        MilestoneSplitProposal proposal = findPending(orderId, proposalId);
        ensurePendingBrigade(order);
        ensureRevision(order, proposal.getBaseRevision());

        List<Milestone> milestones = order.getMilestones();
        Map<String, Map<String, String>> items = proposal.getItems().stream()
                .collect(Collectors.toMap(
                        i -> i.get(MilestoneSplitProposal.KEY_MILESTONE_ID), Function.identity(), (a, b) -> a));
        if (items.size() != milestones.size()
                || milestones.stream()
                        .anyMatch(m -> !items.containsKey(m.getId().toString()))) {
            throw new BusinessException(ErrorCode.ORDER_MILESTONES_CHANGED);
        }

        List<Long> amounts = milestones.stream()
                .map(m -> Long.valueOf(items.get(m.getId().toString()).get(MilestoneSplitProposal.KEY_AMOUNT)))
                .toList();
        // The limits may have changed since the proposal was made
        splitPolicy.validate(milestones.stream().map(Milestone::getTitle).toList(), amounts, order.getTotalAmount());

        for (Milestone m : milestones) {
            Map<String, String> item = items.get(m.getId().toString());
            long amount = Long.parseLong(item.get(MilestoneSplitProposal.KEY_AMOUNT));
            m.setAmount(amount);
            m.setPercentOfTotal(BigDecimal.valueOf(amount * 100)
                    .divide(BigDecimal.valueOf(order.getTotalAmount()), 2, RoundingMode.HALF_UP));
            String dueDate = item.get(MilestoneSplitProposal.KEY_DUE_DATE);
            if (dueDate != null) {
                m.setDueDate(LocalDate.parse(dueDate));
            }
            // The stage payment is a copy of the milestone amount (TZ-1); in PENDING_BRIGADE it is NOT_DUE
            stagePaymentRepository.findByMilestoneId(m.getId()).ifPresent(p -> p.setAmount(BigDecimal.valueOf(amount)));
        }

        close(proposal, SplitProposalStatus.ACCEPTED);
        order.setMilestonesRevision(order.getMilestonesRevision() + 1);
        order.setStatus(OrderStatus.ACTIVE);
        order.setStartedAt(now());
        orderRepository.save(order);
        proposalRepository.save(proposal);

        log.info("Split proposal accepted, order is ACTIVE: orderId={}, proposalId={}", orderId, proposalId);
        notificationService.send(
                order.getBrigade().getId(),
                NotificationState.ORDER,
                "Заказчик принял вашу разбивку",
                "Заказчик принял предложенные суммы этапов заказа «" + order.getTitle()
                        + "». Заказ активен, можно переходить к договору.",
                "/orders/" + order.getId());

        return toDto(proposal, order);
    }

    /** Customer rejects the proposal; the order keeps waiting for the brigade with the customer's split. */
    @Transactional
    public SplitProposalDto reject(UUID orderId, UUID proposalId, UUID customerId, RejectSplitProposalRequest request) {
        Order order = findOrder(orderId);
        checkOwner(order, customerId);
        MilestoneSplitProposal proposal = findPending(orderId, proposalId);

        close(proposal, SplitProposalStatus.REJECTED);
        proposal.setDecisionReason(request != null ? blankToNull(request.reason()) : null);
        proposalRepository.save(proposal);

        log.info("Split proposal rejected: orderId={}, proposalId={}", orderId, proposalId);
        if (order.getBrigade() != null) {
            notificationService.send(
                    order.getBrigade().getId(),
                    NotificationState.ORDER,
                    "Заказчик отклонил вашу разбивку",
                    "Заказчик оставил свои суммы этапов заказа «" + order.getTitle()
                            + "». Примите заказ, предложите другой вариант или откажитесь.",
                    "/orders/" + order.getId());
        }
        return toDto(proposal, order);
    }

    /** Proposals of the order, newest first. Parties of the order and admins. */
    @Transactional(readOnly = true)
    public List<SplitProposalDto> list(UUID orderId, UUID userId) {
        Order order = findOrder(orderId);
        orderAccessChecker.checkAccess(order, userId);
        return proposalRepository.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .map(p -> toDto(p, order))
                .toList();
    }

    /**
     * The customer replaced the milestones: bump the revision, supersede the pending proposal and tell the
     * brigade (if it is already looking at the order). Called inside the transaction that replaced them.
     */
    @Transactional
    public void onMilestonesReplaced(Order order) {
        order.setMilestonesRevision(order.getMilestonesRevision() + 1);
        closePending(order.getId(), SplitProposalStatus.SUPERSEDED);

        if (order.getStatus() == OrderStatus.PUBLISHED) {
            // responses made for the previous milestones become stale (TZ-4)
            orderResponseService.onMilestonesReplaced(order);
        }
        if (order.getStatus() == OrderStatus.PENDING_BRIGADE && order.getBrigade() != null) {
            notificationService.send(
                    order.getBrigade().getId(),
                    NotificationState.ORDER,
                    "Заказчик изменил этапы заказа",
                    "Заказчик изменил этапы заказа «" + order.getTitle() + "». Проверьте их перед принятием.",
                    "/orders/" + order.getId());
        }
    }

    /** Close the pending proposal of the order, if any (brigade accepted or declined the order, order cancelled). */
    @Transactional
    public void closePending(UUID orderId, SplitProposalStatus status) {
        proposalRepository
                .findFirstByOrderIdAndStatus(orderId, SplitProposalStatus.PENDING)
                .ifPresent(p -> {
                    close(p, status);
                    proposalRepository.save(p);
                });
    }

    // ── helpers ──────────────────────────────────────────────────────────

    static Map<UUID, SplitProposalItemRequest> indexItems(
            List<Milestone> milestones, List<SplitProposalItemRequest> items) {
        Set<UUID> milestoneIds = milestones.stream().map(Milestone::getId).collect(Collectors.toSet());
        Map<UUID, SplitProposalItemRequest> byMilestone = new HashMap<>();
        Set<UUID> seen = new HashSet<>();
        for (SplitProposalItemRequest item : items) {
            if (!seen.add(item.milestoneId()) || !milestoneIds.contains(item.milestoneId())) {
                throw new BusinessException(ErrorCode.SPLIT_PROPOSAL_INVALID);
            }
            byMilestone.put(item.milestoneId(), item);
        }
        if (milestones.isEmpty() || byMilestone.size() != milestoneIds.size()) {
            throw new BusinessException(ErrorCode.SPLIT_PROPOSAL_INVALID);
        }
        return byMilestone;
    }

    static Map<String, String> snapshot(Milestone m, SplitProposalItemRequest item) {
        Map<String, String> s = new LinkedHashMap<>();
        s.put(MilestoneSplitProposal.KEY_MILESTONE_ID, m.getId().toString());
        s.put(MilestoneSplitProposal.KEY_TITLE, m.getTitle());
        s.put(MilestoneSplitProposal.KEY_OLD_AMOUNT, String.valueOf(m.getAmount()));
        s.put(MilestoneSplitProposal.KEY_AMOUNT, String.valueOf(item.amount()));
        s.put(
                MilestoneSplitProposal.KEY_OLD_DUE_DATE,
                m.getDueDate() != null ? m.getDueDate().toString() : null);
        LocalDate due = item.dueDate() != null ? item.dueDate() : m.getDueDate();
        s.put(MilestoneSplitProposal.KEY_DUE_DATE, due != null ? due.toString() : null);
        return s;
    }

    private SplitProposalDto toDto(MilestoneSplitProposal p, Order order) {
        List<SplitProposalDto.Item> items = p.getItems().stream()
                .map(i -> new SplitProposalDto.Item(
                        UUID.fromString(i.get(MilestoneSplitProposal.KEY_MILESTONE_ID)),
                        i.get(MilestoneSplitProposal.KEY_TITLE),
                        toLong(i.get(MilestoneSplitProposal.KEY_OLD_AMOUNT)),
                        toLong(i.get(MilestoneSplitProposal.KEY_AMOUNT)),
                        toDate(i.get(MilestoneSplitProposal.KEY_OLD_DUE_DATE)),
                        toDate(i.get(MilestoneSplitProposal.KEY_DUE_DATE))))
                .toList();
        boolean stale = p.getStatus() == SplitProposalStatus.PENDING
                && !Objects.equals(p.getBaseRevision(), order.getMilestonesRevision());
        return new SplitProposalDto(
                p.getId(),
                order.getId(),
                p.getAuthor().getId(),
                p.getAuthor().getFullName(),
                p.getBaseRevision(),
                p.getStatus(),
                p.getComment(),
                p.getDecisionReason(),
                items,
                p.getCreatedAt(),
                p.getDecidedAt(),
                stale);
    }

    private Order findOrder(UUID orderId) {
        return orderRepository
                .findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
    }

    private MilestoneSplitProposal findPending(UUID orderId, UUID proposalId) {
        MilestoneSplitProposal proposal = proposalRepository
                .findByIdAndOrderId(proposalId, orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.SPLIT_PROPOSAL_NOT_FOUND));
        if (proposal.getStatus() != SplitProposalStatus.PENDING) {
            throw new BusinessException(ErrorCode.SPLIT_PROPOSAL_NOT_PENDING);
        }
        return proposal;
    }

    private static void checkOwner(Order order, UUID userId) {
        if (!order.getCustomer().getId().equals(userId)) {
            throw new ForbiddenException("Access denied - you are not the owner of this order");
        }
    }

    private static void ensurePendingBrigade(Order order) {
        if (order.getStatus() != OrderStatus.PENDING_BRIGADE) {
            throw new BusinessException(
                    ErrorCode.ORDER_INVALID_STATUS_TRANSITION,
                    "The milestone split can be negotiated only while the order waits for the brigade");
        }
    }

    private static void ensureRevision(Order order, Integer revision) {
        if (!Objects.equals(order.getMilestonesRevision(), revision)) {
            throw new BusinessException(ErrorCode.ORDER_MILESTONES_CHANGED);
        }
    }

    private void close(MilestoneSplitProposal p, SplitProposalStatus status) {
        p.setStatus(status);
        p.setDecidedAt(now());
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static Long toLong(String s) {
        return s != null ? Long.valueOf(s) : null;
    }

    private static LocalDate toDate(String s) {
        return s != null ? LocalDate.parse(s) : null;
    }
}
