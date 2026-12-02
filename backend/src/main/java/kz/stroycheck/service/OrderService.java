package kz.stroycheck.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.dto.AssignBrigadeRequest;
import kz.stroycheck.dto.CancelOrderRequest;
import kz.stroycheck.dto.CreateOrderRequest;
import kz.stroycheck.dto.OrderDto;
import kz.stroycheck.dto.OrderListDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.UpdateOrderRequest;
import kz.stroycheck.entity.MilestoneStatus;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderResponseStatus;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.Specialization;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.OrderResponseRepository;
import kz.stroycheck.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for order lifecycle management.
 * <p>
 * State machine: DRAFT → PENDING_BRIGADE → ACTIVE → IN_PROGRESS → COMPLETED/CANCELLED; or
 * DRAFT → PUBLISHED → ACTIVE (a brigade response is chosen, see {@link OrderResponseService}).
 * COMPLETED requires all milestones accepted and all stage payments confirmed.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final BrigadeRepository brigadeRepository;
    private final kz.stroycheck.security.OrderAccessChecker orderAccessChecker;
    private final kz.stroycheck.mapper.OrderMapper orderMapper;
    private final NotificationService notificationService;
    private final kz.stroycheck.repository.StagePaymentRepository stagePaymentRepository;
    private final MilestoneSplitService milestoneSplitService;
    private final OrderResponseService orderResponseService;
    private final OrderResponseRepository orderResponseRepository;
    private final OrderChatService orderChatService;
    private final Clock clock;

    /**
     * Create a new order in DRAFT status.
     */
    @Transactional
    public OrderDto createOrder(UUID customerId, CreateOrderRequest request) {
        User customer = userRepository
                .findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));

        Order order = Order.builder()
                .customer(customer)
                .title(request.title())
                .description(request.description())
                .address(request.address())
                .city(request.city())
                .totalAmount(request.totalAmount())
                .specializations(distinct(request.specializations()))
                .build();

        order = orderRepository.save(order);
        log.info("Order created: id={}, customerId={}", order.getId(), customerId);
        return orderMapper.toDto(order);
    }

    /**
     * Get order by ID with access check.
     */
    @Transactional(readOnly = true)
    public OrderDto getOrderById(UUID orderId, UUID userId) {
        Order order = orderRepository
                .findByIdWithMilestones(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
        checkAccess(order, userId);
        OrderDto dto = orderMapper.toDto(order);
        if (order.getStatus() == OrderStatus.PUBLISHED
                && order.getCustomer().getId().equals(userId)) {
            dto = dto.withResponsesCount(
                    (int) orderResponseRepository.countByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING));
        }
        return dto;
    }

    /**
     * List orders for the current user based on role.
     */
    @Transactional(readOnly = true)
    public PageResponse<OrderListDto> listOrders(UUID userId, String role, OrderStatus status, int page, int size) {
        PageRequest pageRequest = kz.stroycheck.util.PageUtils.createPageRequest(page, size);
        Page<Order> orders;

        if ("BRIGADE".equals(role)) {
            orders = status != null
                    ? orderRepository.findByBrigadeIdAndStatusOrderByCreatedAtDesc(userId, status, pageRequest)
                    : orderRepository.findByBrigadeIdOrderByCreatedAtDesc(userId, pageRequest);
        } else {
            orders = status != null
                    ? orderRepository.findByCustomerIdAndStatusOrderByCreatedAtDesc(userId, status, pageRequest)
                    : orderRepository.findByCustomerIdOrderByCreatedAtDesc(userId, pageRequest);
        }

        List<OrderListDto> items =
                orders.getContent().stream().map(orderMapper::toListDto).toList();
        if (!"BRIGADE".equals(role)) {
            items = withResponsesCounts(orders.getContent(), items);
        }
        if ("BRIGADE".equals(role) || "CUSTOMER".equals(role)) {
            items = withUnreadMessages(userId, orders.getContent(), items);
        }

        return PageResponse.of(items, orders.getTotalElements(), page, size);
    }

    /**
     * Update order (only in DRAFT status: a published order cannot be edited, take it off publication first).
     */
    @Transactional
    public OrderDto updateOrder(UUID orderId, UUID userId, UpdateOrderRequest request) {
        Order order = findOrderById(orderId);
        checkOwner(order, userId);
        ensureStatus(order, OrderStatus.DRAFT);

        if (request.title() != null) order.setTitle(request.title());
        if (request.description() != null) order.setDescription(request.description());
        if (request.address() != null) order.setAddress(request.address());
        if (request.city() != null) order.setCity(request.city());
        if (request.totalAmount() != null) order.setTotalAmount(request.totalAmount());
        if (request.specializations() != null) order.setSpecializations(distinct(request.specializations()));

        order = orderRepository.save(order);
        log.info("Order updated: id={}", orderId);
        return orderMapper.toDto(order);
    }

    /**
     * Delete order (only DRAFT, only owner).
     */
    @Transactional
    public void deleteOrder(UUID orderId, UUID userId) {
        Order order = findOrderById(orderId);
        checkOwner(order, userId);
        ensureStatus(order, OrderStatus.DRAFT);

        orderRepository.delete(order);
        log.info("Order deleted: id={}", orderId);
    }

    /**
     * Assign a brigade to the order. Status: DRAFT → PENDING_BRIGADE.
     */
    @Transactional
    public OrderDto assignBrigade(UUID orderId, UUID customerId, AssignBrigadeRequest request) {
        Order order = findOrderById(orderId);
        checkOwner(order, customerId);
        ensureStatus(order, OrderStatus.DRAFT);

        User brigade = userRepository
                .findById(request.brigadeUserId())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BRIGADE_NOT_FOUND));

        if (brigade.getRole() != UserRole.BRIGADE) {
            throw new BusinessException(ErrorCode.BRIGADE_NOT_FOUND, "The specified user is not a brigade");
        }
        // The catalog shows only verified brigades; the API must not allow assigning others
        boolean verified = brigadeRepository
                .findByUserId(brigade.getId())
                .map(bp -> Boolean.TRUE.equals(bp.getIsVerified()))
                .orElse(false);
        if (!verified) {
            throw new BusinessException(ErrorCode.BRIGADE_NOT_VERIFIED);
        }

        order.setBrigade(brigade);
        order.setStatus(OrderStatus.PENDING_BRIGADE);
        order = orderRepository.save(order);

        log.info("Brigade assigned: orderId={}, brigadeId={}", orderId, request.brigadeUserId());

        notificationService.send(
                request.brigadeUserId(),
                kz.stroycheck.entity.NotificationState.ORDER,
                "Новый заказ назначен",
                "Заказчик назначил вам заказ «" + order.getTitle() + "». Примите или отклоните его.",
                "/orders/" + order.getId());

        return orderMapper.toDto(order);
    }

    /**
     * Brigade accepts the order with the customer's milestone split. Status: PENDING_BRIGADE → ACTIVE.
     *
     * @param milestonesRevision the milestone revision the brigade saw; if the customer changed the milestones
     *                           since then, {@code ORDER_MILESTONES_CHANGED} (409)
     */
    @Transactional
    public OrderDto acceptOrder(UUID orderId, UUID brigadeUserId, Integer milestonesRevision) {
        Order order = findOrderById(orderId);
        checkBrigade(order, brigadeUserId);
        ensureStatus(order, OrderStatus.PENDING_BRIGADE);
        if (!java.util.Objects.equals(order.getMilestonesRevision(), milestonesRevision)) {
            throw new BusinessException(ErrorCode.ORDER_MILESTONES_CHANGED);
        }

        // The brigade agreed to the customer's split: its own pending proposal is no longer needed
        milestoneSplitService.closePending(orderId, kz.stroycheck.entity.SplitProposalStatus.WITHDRAWN);

        order.setStatus(OrderStatus.ACTIVE);
        order.setStartedAt(OffsetDateTime.now(clock));
        order = orderRepository.save(order);

        log.info("Order accepted by brigade: orderId={}", orderId);

        notificationService.send(
                order.getCustomer().getId(),
                kz.stroycheck.entity.NotificationState.ORDER,
                "Бригада приняла заказ",
                "Бригада приняла заказ «" + order.getTitle() + "». Теперь вы можете перейти к подписанию договора.",
                "/orders/" + order.getId());

        return orderMapper.toDto(order);
    }

    /**
     * Brigade rejects the order. Status: PENDING_BRIGADE → DRAFT (brigade removed).
     */
    @Transactional
    public OrderDto rejectOrder(UUID orderId, UUID brigadeUserId) {
        Order order = findOrderById(orderId);
        checkBrigade(order, brigadeUserId);
        ensureStatus(order, OrderStatus.PENDING_BRIGADE);

        milestoneSplitService.closePending(orderId, kz.stroycheck.entity.SplitProposalStatus.WITHDRAWN);
        order.setBrigade(null);
        order.setStatus(OrderStatus.DRAFT);
        order = orderRepository.save(order);

        log.info("Order rejected by brigade: orderId={}", orderId);

        notificationService.send(
                order.getCustomer().getId(),
                kz.stroycheck.entity.NotificationState.ORDER,
                "Бригада отклонила заказ",
                "Бригада отклонила заказ «" + order.getTitle() + "». Выберите другую бригаду.",
                "/orders/" + order.getId());

        return orderMapper.toDto(order);
    }

    /**
     * Cancel the order. Business rule: cannot cancel if any milestone is CONFIRMED.
     */
    @Transactional
    public OrderDto cancelOrder(UUID orderId, UUID userId, CancelOrderRequest request) {
        // Row lock: cancelling cannot interleave with a response being submitted or chosen
        Order order = orderRepository
                .findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
        checkOwner(order, userId);

        if (order.getStatus() == OrderStatus.COMPLETED || order.getStatus() == OrderStatus.CANCELLED) {
            throw new BusinessException(ErrorCode.ORDER_INVALID_STATUS_TRANSITION);
        }

        boolean hasConfirmed = order.getMilestones().stream().anyMatch(m -> m.getStatus() == MilestoneStatus.CONFIRMED);
        if (hasConfirmed) {
            throw new BusinessException(ErrorCode.ORDER_CANNOT_CANCEL);
        }

        milestoneSplitService.closePending(orderId, kz.stroycheck.entity.SplitProposalStatus.SUPERSEDED);
        if (order.getStatus() == OrderStatus.PUBLISHED) {
            orderResponseService.closeActive(
                    order, OrderResponseStatus.CLOSED, "Заказчик отменил заказ", "Заказчик отменил заказ");
        }
        order.setStatus(OrderStatus.CANCELLED);
        order.setCancelledAt(OffsetDateTime.now(clock));
        order.setCancellationReason(request != null ? request.reason() : null);
        order = orderRepository.save(order);

        log.info("Order cancelled: orderId={}", orderId);
        return orderMapper.toDto(order);
    }

    /**
     * Set contract URL on the order.
     */
    @Transactional
    public OrderDto setContractUrl(UUID orderId, UUID userId, String contractUrl) {
        Order order = findOrderById(orderId);
        checkOwner(order, userId);
        order.setContractUrl(contractUrl);
        order = orderRepository.save(order);
        return orderMapper.toDto(order);
    }

    /**
     * Transition order to IN_PROGRESS (called when first milestone is submitted).
     */
    @Transactional
    public void transitionToInProgress(UUID orderId) {
        Order order = findOrderById(orderId);
        if (order.getStatus() == OrderStatus.ACTIVE) {
            order.setStatus(OrderStatus.IN_PROGRESS);
            orderRepository.save(order);
            log.info("Order transitioned to IN_PROGRESS: orderId={}", orderId);
        }
    }

    /**
     * Mark the order as COMPLETED when all milestones are CONFIRMED and all their stage payments are
     * CONFIRMED (direct payments, TZ-1). Called after milestone confirmation and after payment confirmation.
     */
    @Transactional
    public void checkAndCompleteOrder(UUID orderId) {
        Order order = orderRepository
                .findByIdWithMilestones(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));

        boolean allConfirmed = !order.getMilestones().isEmpty()
                && order.getMilestones().stream().allMatch(m -> m.getStatus() == MilestoneStatus.CONFIRMED);

        boolean allPaid = allConfirmed
                && stagePaymentRepository.countByOrderIdAndStatus(
                                orderId, kz.stroycheck.entity.StagePaymentStatus.CONFIRMED)
                        == order.getMilestones().size();

        if (allConfirmed && allPaid && order.getStatus() != OrderStatus.COMPLETED) {
            order.setStatus(OrderStatus.COMPLETED);
            order.setCompletedAt(OffsetDateTime.now(clock));
            orderRepository.save(order);

            if (order.getBrigade() != null) {
                brigadeRepository.findByUserId(order.getBrigade().getId()).ifPresent(bp -> {
                    bp.setTotalOrders(bp.getTotalOrders() + 1);
                    brigadeRepository.save(bp);
                });
            }

            log.info("Order completed: orderId={}", orderId);
        }
    }

    // ── Private helpers ──────────────────────────────────────────

    private static List<Specialization> distinct(List<Specialization> specializations) {
        return specializations == null
                ? new java.util.ArrayList<>()
                : new java.util.ArrayList<>(new java.util.LinkedHashSet<>(specializations));
    }

    /** Fills in the number of PENDING responses of the customer's published orders. */
    private List<OrderListDto> withResponsesCounts(List<Order> orders, List<OrderListDto> items) {
        List<UUID> publishedIds = orders.stream()
                .filter(o -> o.getStatus() == OrderStatus.PUBLISHED)
                .map(Order::getId)
                .toList();
        if (publishedIds.isEmpty()) {
            return items;
        }
        Map<UUID, Integer> counts = new HashMap<>();
        for (Object[] row : orderResponseRepository.countPendingByOrderIds(publishedIds)) {
            counts.put((UUID) row[0], ((Number) row[1]).intValue());
        }
        return items.stream()
                .map(i ->
                        i.status() == OrderStatus.PUBLISHED ? i.withResponsesCount(counts.getOrDefault(i.id(), 0)) : i)
                .toList();
    }

    /** Fills in unread chat messages of orders that have a brigade (one query for the whole page). */
    private List<OrderListDto> withUnreadMessages(UUID userId, List<Order> orders, List<OrderListDto> items) {
        java.util.Set<UUID> withBrigade = orders.stream()
                .filter(o -> o.getBrigade() != null)
                .map(Order::getId)
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
        if (withBrigade.isEmpty()) {
            return items;
        }
        Map<UUID, Integer> unread = orderChatService.countUnread(userId, withBrigade);
        return items.stream()
                .map(i -> withBrigade.contains(i.id()) ? i.withUnreadMessages(unread.getOrDefault(i.id(), 0)) : i)
                .toList();
    }

    private Order findOrderById(UUID orderId) {
        return orderRepository
                .findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
    }

    private void checkOwner(Order order, UUID userId) {
        if (!order.getCustomer().getId().equals(userId)) {
            throw new ForbiddenException("Access denied - you are not the owner of this order");
        }
    }

    private void checkBrigade(Order order, UUID userId) {
        if (order.getBrigade() == null || !order.getBrigade().getId().equals(userId)) {
            throw new ForbiddenException("Access denied - you are not assigned to this order");
        }
    }

    private void checkAccess(Order order, UUID userId) {
        orderAccessChecker.checkAccess(order, userId);
    }

    private void ensureStatus(Order order, OrderStatus expected) {
        if (order.getStatus() != expected) {
            throw new BusinessException(
                    ErrorCode.ORDER_INVALID_STATUS_TRANSITION,
                    String.format("Expected status %s, current: %s", expected, order.getStatus()));
        }
    }
}
