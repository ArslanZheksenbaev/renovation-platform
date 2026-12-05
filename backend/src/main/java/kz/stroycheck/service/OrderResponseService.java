package kz.stroycheck.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kz.stroycheck.config.ResponsesProperties;
import kz.stroycheck.dto.CreateOrderResponseRequest;
import kz.stroycheck.dto.OrderDto;
import kz.stroycheck.dto.OrderResponseDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.RejectOrderResponseRequest;
import kz.stroycheck.dto.SplitProposalItemRequest;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.MilestoneSplitProposal;
import kz.stroycheck.entity.NotificationState;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderResponse;
import kz.stroycheck.entity.OrderResponseStatus;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.mapper.OrderMapper;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.OrderResponseRepository;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.util.PageUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Brigade responses to published orders (TZ-4, sections 6.3 and 7).
 * <p>
 * A brigade agrees with the customer's milestone split or proposes its own split of the same order amount. The
 * customer chooses one response: that is the agreement of both parties, so the order becomes {@code ACTIVE} at
 * once and the brigade is assigned (same as accepting a split proposal in {@link MilestoneSplitService}).
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderResponseService {

    static final String CLOSED_OTHER_BRIGADE = "Заказчик выбрал другую бригаду";

    private final OrderRepository orderRepository;
    private final OrderResponseRepository responseRepository;
    private final BrigadeRepository brigadeRepository;
    private final StagePaymentRepository stagePaymentRepository;
    private final MilestoneSplitPolicy splitPolicy;
    private final NotificationService notificationService;
    private final OrderResponseAssembler assembler;
    private final OrderMapper orderMapper;
    private final ResponsesProperties properties;
    private final Clock clock;

    // ── Brigade ──────────────────────────────────────────────────────────

    /** Creates the brigade's response or updates its active one. */
    @Transactional
    public OrderResponseDto submit(UUID orderId, UUID brigadeUserId, CreateOrderResponseRequest request) {
        properties.requireEnabled();
        Order order = lockOrder(orderId);
        if (order.getCustomer().getId().equals(brigadeUserId)) {
            throw new ForbiddenException("You cannot respond to your own order");
        }
        BrigadeProfile profile = requireVerified(brigadeUserId);
        if (order.getStatus() != OrderStatus.PUBLISHED || isExpired(order)) {
            throw new BusinessException(
                    ErrorCode.ORDER_INVALID_STATUS_TRANSITION, "The order is not open for responses");
        }
        if (!Objects.equals(order.getMilestonesRevision(), request.baseRevision())) {
            throw new BusinessException(ErrorCode.ORDER_MILESTONES_CHANGED);
        }

        List<Map<String, String>> items = buildOwnSplit(order, request.items());

        OrderResponse existing = responseRepository
                .findFirstByOrderIdAndBrigadeIdAndStatus(orderId, brigadeUserId, OrderResponseStatus.PENDING)
                .orElse(null);
        boolean update = existing != null;
        OrderResponse response;
        if (update) {
            response = existing;
            response.setBaseRevision(order.getMilestonesRevision());
            response.setItems(items);
            response.setComment(blankToNull(request.comment()));
        } else {
            if (order.getPublishedAt() != null
                    && responseRepository.existsRejectedSince(orderId, brigadeUserId, order.getPublishedAt())) {
                throw new BusinessException(ErrorCode.RESPONSE_REJECTED_BEFORE);
            }
            if (responseRepository.countByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING)
                    >= properties.getMaxPerOrder()) {
                throw new BusinessException(ErrorCode.ORDER_RESPONSES_LIMIT);
            }
            if (responseRepository.countByBrigadeIdAndStatus(brigadeUserId, OrderResponseStatus.PENDING)
                    >= properties.getMaxActivePerBrigade()) {
                throw new BusinessException(ErrorCode.RESPONSE_LIMIT_REACHED);
            }
            response = OrderResponse.builder()
                    .order(order)
                    .brigade(profile.getUser())
                    .baseRevision(order.getMilestonesRevision())
                    .items(items)
                    .comment(blankToNull(request.comment()))
                    .build();
        }
        response = responseRepository.save(response);

        String brigadeName = profile.getUser().getFullName();
        log.info("Order response {}: orderId={}, brigadeId={}", update ? "updated" : "created", orderId, brigadeUserId);
        notificationService.send(
                order.getCustomer().getId(),
                NotificationState.ORDER,
                update ? "Бригада обновила отклик" : "Новый отклик на заказ",
                update
                        ? "Бригада «" + brigadeName + "» обновила отклик на заказ «" + order.getTitle() + "»."
                        : "Бригада «" + brigadeName + "» откликнулась на заказ «" + order.getTitle() + "».",
                orderLink(order));

        return assembler.toDto(response);
    }

    /** Brigade withdraws its active response. */
    @Transactional
    public OrderResponseDto withdraw(UUID orderId, UUID brigadeUserId) {
        properties.requireEnabled();
        // Lock first, then read the response: select/unpublish cannot slip in between
        lockOrder(orderId);
        OrderResponse response = responseRepository
                .findFirstByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, brigadeUserId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.RESPONSE_NOT_FOUND));
        if (response.getStatus() != OrderResponseStatus.PENDING) {
            throw new BusinessException(ErrorCode.RESPONSE_NOT_PENDING);
        }
        decide(response, OrderResponseStatus.WITHDRAWN, null);
        responseRepository.save(response);

        Order order = response.getOrder();
        log.info("Order response withdrawn: orderId={}, brigadeId={}", orderId, brigadeUserId);
        notificationService.send(
                order.getCustomer().getId(),
                NotificationState.ORDER,
                "Бригада отозвала отклик",
                "Бригада «" + response.getBrigade().getFullName() + "» отозвала отклик на заказ «" + order.getTitle()
                        + "».",
                orderLink(order));
        return assembler.toDto(response);
    }

    /** The brigade's responses to all orders, newest first. */
    @Transactional(readOnly = true)
    public PageResponse<OrderResponseDto> listMine(UUID brigadeUserId, OrderResponseStatus status, int page, int size) {
        properties.requireEnabled();
        PageRequest pageRequest = PageUtils.createPageRequest(page, size);
        Page<OrderResponse> responses = status != null
                ? responseRepository.findByBrigadeIdAndStatusOrderByCreatedAtDesc(brigadeUserId, status, pageRequest)
                : responseRepository.findByBrigadeIdOrderByCreatedAtDesc(brigadeUserId, pageRequest);
        return PageResponse.of(assembler.toDtos(responses.getContent()), responses.getTotalElements(), page, size);
    }

    // ── Customer ─────────────────────────────────────────────────────────

    /**
     * Responses of the order. The customer sees all of them (agreeing ones first, then by rating, stale ones at the
     * end, decided ones last); a brigade sees only its own.
     */
    @Transactional(readOnly = true)
    public List<OrderResponseDto> list(UUID orderId, UUID userId, String role) {
        properties.requireEnabled();
        Order order = orderRepository
                .findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
        if (order.getCustomer().getId().equals(userId)) {
            return assembler.toDtos(responseRepository.findByOrderIdOrderByCreatedAtDesc(orderId)).stream()
                    .sorted(CUSTOMER_ORDER)
                    .toList();
        }
        if (!"BRIGADE".equals(role)) {
            throw new ForbiddenException("Access denied - you are not the owner of this order");
        }
        return assembler.toDtos(responseRepository.findByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, userId));
    }

    /** Customer rejects a response; the brigade can respond again only after the order is re-published. */
    @Transactional
    public OrderResponseDto reject(UUID orderId, UUID responseId, UUID customerId, RejectOrderResponseRequest request) {
        properties.requireEnabled();
        Order order = lockOrder(orderId);
        checkOwner(order, customerId);
        OrderResponse response = findPending(orderId, responseId);

        decide(response, OrderResponseStatus.REJECTED, request != null ? blankToNull(request.reason()) : null);
        responseRepository.save(response);

        log.info("Order response rejected: orderId={}, responseId={}", orderId, responseId);
        String reason = response.getDecisionReason();
        notificationService.send(
                response.getBrigade().getId(),
                NotificationState.ORDER,
                "Отклик отклонён",
                "Заказчик отклонил ваш отклик на «" + order.getTitle() + "»" + (reason != null ? ": " + reason : "."),
                "/responses");
        return assembler.toDto(response);
    }

    /**
     * Customer chooses a response: the split of the response is applied, the brigade is assigned and the order
     * becomes ACTIVE. The other active responses are closed.
     */
    @Transactional
    public OrderDto select(UUID orderId, UUID responseId, UUID customerId) {
        properties.requireEnabled();
        Order order = lockOrder(orderId);
        checkOwner(order, customerId);
        // A second choice (double click, two tabs) finds the response already SELECTED: 409
        OrderResponse response = findPending(orderId, responseId);
        if (order.getStatus() != OrderStatus.PUBLISHED) {
            throw new BusinessException(
                    ErrorCode.ORDER_INVALID_STATUS_TRANSITION,
                    "Expected status PUBLISHED, current: " + order.getStatus());
        }
        if (isExpired(order)) {
            throw new BusinessException(ErrorCode.ORDER_INVALID_STATUS_TRANSITION, "The publication has expired");
        }
        if (!Objects.equals(response.getBaseRevision(), order.getMilestonesRevision())) {
            throw new BusinessException(ErrorCode.ORDER_MILESTONES_CHANGED);
        }
        requireVerified(response.getBrigade().getId());

        if (response.getItems() != null) {
            applySplit(order, response.getItems());
            order.setMilestonesRevision(order.getMilestonesRevision() + 1);
        }

        order.setBrigade(response.getBrigade());
        order.setStatus(OrderStatus.ACTIVE);
        order.setStartedAt(now());
        order = orderRepository.save(order);

        decide(response, OrderResponseStatus.SELECTED, null);
        responseRepository.save(response);
        log.info(
                "Order response selected, order is ACTIVE: orderId={}, responseId={}, brigadeId={}",
                orderId,
                responseId,
                response.getBrigade().getId());

        notificationService.send(
                response.getBrigade().getId(),
                NotificationState.ORDER,
                "Вас выбрали исполнителем",
                "Вас выбрали исполнителем заказа «" + order.getTitle() + "». Перейдите к договору.",
                orderLink(order));
        closeActive(order, OrderResponseStatus.CLOSED, CLOSED_OTHER_BRIGADE, "Заказчик выбрал другую бригаду");

        return orderMapper.toDto(order);
    }

    // ── Order lifecycle hooks ────────────────────────────────────────────

    /**
     * Closes all active responses of the order with the given final status and tells the brigades (except for
     * {@code EXPIRED}, which the customer is told about instead).
     *
     * @param notificationBody text of the "order closed" notification; {@code null} for no notification
     */
    @Transactional
    public int closeActive(Order order, OrderResponseStatus status, String reason, String notificationBody) {
        List<OrderResponse> pending =
                responseRepository.findByOrderIdAndStatus(order.getId(), OrderResponseStatus.PENDING);
        for (OrderResponse r : pending) {
            decide(r, status, reason);
        }
        responseRepository.saveAll(pending);
        if (notificationBody != null) {
            for (OrderResponse r : pending) {
                notificationService.send(
                        r.getBrigade().getId(),
                        NotificationState.ORDER,
                        "Заказ закрыт",
                        "Заказ «" + order.getTitle() + "» закрыт. " + notificationBody + ".",
                        "/responses");
            }
        }
        return pending.size();
    }

    /**
     * The customer replaced the milestones of a published order (revision already bumped): tell the brigades whose
     * response was up to date until now to update it.
     */
    @Transactional
    public void onMilestonesReplaced(Order order) {
        int previous = order.getMilestonesRevision() - 1;
        for (OrderResponse r : responseRepository.findByOrderIdAndStatus(order.getId(), OrderResponseStatus.PENDING)) {
            if (r.getBaseRevision() != null && r.getBaseRevision() == previous) {
                notificationService.send(
                        r.getBrigade().getId(),
                        NotificationState.ORDER,
                        "Заказчик изменил этапы",
                        "Заказчик изменил этапы заказа «" + order.getTitle() + "» — обновите отклик.",
                        "/feed/" + order.getId());
            }
        }
    }

    // ── helpers ──────────────────────────────────────────────────────────

    /**
     * Validates the brigade's own split and returns its snapshot; {@code null} for "agrees with the customer's
     * split" (no items, or items equal to the current split).
     */
    private List<Map<String, String>> buildOwnSplit(Order order, List<SplitProposalItemRequest> requested) {
        if (requested == null || requested.isEmpty()) {
            return null;
        }
        List<Milestone> milestones = order.getMilestones();
        Map<UUID, SplitProposalItemRequest> byMilestone = MilestoneSplitService.indexItems(milestones, requested);

        List<Long> amounts = milestones.stream()
                .map(m -> byMilestone.get(m.getId()).amount())
                .toList();
        long sum = amounts.stream().mapToLong(Long::longValue).sum();
        if (sum != order.getTotalAmount()) {
            throw new BusinessException(
                    ErrorCode.ORDER_AMOUNT_MISMATCH,
                    "Milestone amounts add up to " + sum + ", the order amount is " + order.getTotalAmount());
        }
        splitPolicy.validate(milestones.stream().map(Milestone::getTitle).toList(), amounts, order.getTotalAmount());

        boolean changed = milestones.stream().anyMatch(m -> {
            SplitProposalItemRequest item = byMilestone.get(m.getId());
            return !item.amount().equals(m.getAmount())
                    || (item.dueDate() != null && !item.dueDate().equals(m.getDueDate()));
        });
        if (!changed) {
            return null;
        }
        return milestones.stream()
                .map(m -> MilestoneSplitService.snapshot(m, byMilestone.get(m.getId())))
                .toList();
    }

    /** Applies the amounts and due dates of the chosen response to the milestones (as accepting a split proposal). */
    private void applySplit(Order order, List<Map<String, String>> snapshot) {
        List<Milestone> milestones = order.getMilestones();
        Map<String, Map<String, String>> items = snapshot.stream()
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
        // The limits may have changed since the response was made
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
            // The stage payment is a copy of the milestone amount (TZ-1)
            stagePaymentRepository.findByMilestoneId(m.getId()).ifPresent(p -> p.setAmount(BigDecimal.valueOf(amount)));
        }
    }

    private BrigadeProfile requireVerified(UUID brigadeUserId) {
        BrigadeProfile profile = brigadeRepository.findByUserId(brigadeUserId).orElse(null);
        if (profile == null || !Boolean.TRUE.equals(profile.getIsVerified())) {
            throw new BusinessException(ErrorCode.BRIGADE_NOT_VERIFIED);
        }
        return profile;
    }

    private OrderResponse findPending(UUID orderId, UUID responseId) {
        OrderResponse response = responseRepository
                .findByIdAndOrderId(responseId, orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.RESPONSE_NOT_FOUND));
        if (response.getStatus() != OrderResponseStatus.PENDING) {
            throw new BusinessException(ErrorCode.RESPONSE_NOT_PENDING);
        }
        return response;
    }

    /**
     * Locks the order row ({@code SELECT ... FOR UPDATE}) at the start of every mutation: submit, withdraw, reject,
     * select, unpublish, expiry and cancel are serialized per order, so all checks below see fresh data.
     */
    private Order lockOrder(UUID orderId) {
        return orderRepository
                .findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
    }

    private static void checkOwner(Order order, UUID userId) {
        if (!order.getCustomer().getId().equals(userId)) {
            throw new ForbiddenException("Access denied - you are not the owner of this order");
        }
    }

    private boolean isExpired(Order order) {
        return order.getPublicationExpiresAt() != null
                && !order.getPublicationExpiresAt().isAfter(now());
    }

    private void decide(OrderResponse r, OrderResponseStatus status, String reason) {
        r.setStatus(status);
        r.setDecisionReason(reason);
        r.setDecidedAt(now());
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private static String orderLink(Order order) {
        return "/orders/" + order.getId();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** Pending, up-to-date responses first (agreeing ones first, then by rating), then stale, then decided ones. */
    private static final Comparator<OrderResponseDto> CUSTOMER_ORDER = Comparator.comparingInt(
                    (OrderResponseDto r) -> r.status() != OrderResponseStatus.PENDING ? 2 : r.stale() ? 1 : 0)
            .thenComparing(r -> !r.agreesWithCustomerSplit())
            .thenComparing(
                    r -> r.brigade().rating() != null ? r.brigade().rating() : BigDecimal.ZERO,
                    Comparator.reverseOrder());
}
