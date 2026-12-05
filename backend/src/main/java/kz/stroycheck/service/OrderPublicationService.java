package kz.stroycheck.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import kz.stroycheck.config.FeedNotificationConfig;
import kz.stroycheck.config.ResponsesProperties;
import kz.stroycheck.dto.OrderDto;
import kz.stroycheck.entity.NotificationState;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderResponseStatus;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.mapper.OrderMapper;
import kz.stroycheck.repository.MilestoneCriterionRepository;
import kz.stroycheck.repository.OrderRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Publication of orders (TZ-4, section 5): {@code DRAFT -> PUBLISHED}, taking the order off publication and the
 * expiry of the publication period.
 */
@Slf4j
@Service
public class OrderPublicationService {

    static final int MAX_SPECIALIZATIONS = 3;

    private final OrderRepository orderRepository;
    private final MilestoneCriterionRepository criterionRepository;
    private final OrderResponseService responseService;
    private final NewOrderBroadcaster broadcaster;
    private final NotificationService notificationService;
    private final OrderMapper orderMapper;
    private final ResponsesProperties properties;
    private final Clock clock;
    private final Executor broadcastExecutor;

    public OrderPublicationService(
            OrderRepository orderRepository,
            MilestoneCriterionRepository criterionRepository,
            OrderResponseService responseService,
            NewOrderBroadcaster broadcaster,
            NotificationService notificationService,
            OrderMapper orderMapper,
            ResponsesProperties properties,
            Clock clock,
            @Qualifier(FeedNotificationConfig.EXECUTOR_BEAN) Executor broadcastExecutor) {
        this.orderRepository = orderRepository;
        this.criterionRepository = criterionRepository;
        this.responseService = responseService;
        this.broadcaster = broadcaster;
        this.notificationService = notificationService;
        this.orderMapper = orderMapper;
        this.properties = properties;
        this.clock = clock;
        this.broadcastExecutor = broadcastExecutor;
    }

    /** DRAFT -> PUBLISHED. Checks that the order is ready (milestones add up, criteria, specializations). */
    @Transactional
    public OrderDto publish(UUID orderId, UUID customerId) {
        properties.requireEnabled();
        Order order = findOrder(orderId);
        checkOwner(order, customerId);
        if (order.getStatus() != OrderStatus.DRAFT || order.getBrigade() != null) {
            throw new BusinessException(
                    ErrorCode.ORDER_INVALID_STATUS_TRANSITION,
                    "Only a draft order without a brigade can be published, current status: " + order.getStatus());
        }
        List<String> problems = publishProblems(order);
        if (!problems.isEmpty()) {
            throw new BusinessException(ErrorCode.ORDER_NOT_PUBLISHABLE, String.join("; ", problems));
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        order.setStatus(OrderStatus.PUBLISHED);
        order.setPublishedAt(now);
        order.setPublicationExpiresAt(now.plusDays(properties.getPublicationDays()));
        order = orderRepository.save(order);
        log.info("Order published: orderId={}, expiresAt={}", orderId, order.getPublicationExpiresAt());

        scheduleBroadcast(order.getId());
        return orderMapper.toDto(order).withResponsesCount(0);
    }

    /** PUBLISHED -> DRAFT by the customer; the active responses are closed and the brigades told. */
    @Transactional
    public OrderDto unpublish(UUID orderId, UUID customerId) {
        properties.requireEnabled();
        Order order = findOrder(orderId);
        checkOwner(order, customerId);
        if (order.getStatus() != OrderStatus.PUBLISHED) {
            throw new BusinessException(
                    ErrorCode.ORDER_INVALID_STATUS_TRANSITION,
                    "Expected status PUBLISHED, current: " + order.getStatus());
        }
        order.setStatus(OrderStatus.DRAFT);
        order = orderRepository.save(order);
        responseService.closeActive(
                order,
                OrderResponseStatus.CLOSED,
                "Заказчик снял заказ с публикации",
                "Заказчик снял заказ с публикации");
        log.info("Order unpublished: orderId={}", orderId);
        return orderMapper.toDto(order).withResponsesCount(0);
    }

    /**
     * The publication period of the order has passed: back to DRAFT, active responses become EXPIRED (they stay
     * visible to the customer), the customer is told. Used by the scheduler.
     *
     * @return {@code false} if the order is not (or not yet) expired
     */
    @Transactional
    public boolean expire(UUID orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        OffsetDateTime now = OffsetDateTime.now(clock);
        if (order == null
                || order.getStatus() != OrderStatus.PUBLISHED
                || order.getPublicationExpiresAt() == null
                || order.getPublicationExpiresAt().isAfter(now)) {
            return false;
        }
        order.setStatus(OrderStatus.DRAFT);
        orderRepository.save(order);
        responseService.closeActive(order, OrderResponseStatus.EXPIRED, "Срок публикации заказа истёк", null);

        notificationService.send(
                order.getCustomer().getId(),
                NotificationState.ORDER,
                "Срок публикации истёк",
                "Срок публикации заказа «" + order.getTitle()
                        + "» истёк. Опубликуйте его снова или выберите бригаду из каталога.",
                "/orders/" + order.getId());
        log.info("Order publication expired: orderId={}", orderId);
        return true;
    }

    // ── helpers ──────────────────────────────────────────────────────────

    /** Reasons why the order cannot be published yet (TZ-4, 5.1). */
    List<String> publishProblems(Order order) {
        List<String> problems = new ArrayList<>();
        if (order.getMilestones().isEmpty()) {
            problems.add("The order has no milestones");
        } else {
            long sum =
                    order.getMilestones().stream().mapToLong(m -> m.getAmount()).sum();
            if (sum != order.getTotalAmount()) {
                problems.add("Milestone amounts add up to " + sum + ", the order amount is " + order.getTotalAmount());
            }
            List<String> withoutCriteria = criterionRepository.findMilestonesWithoutCriteria(order.getId());
            if (!withoutCriteria.isEmpty()) {
                problems.add("Acceptance criteria are missing for milestones: " + String.join(", ", withoutCriteria));
            }
        }
        int specs =
                order.getSpecializations() != null ? order.getSpecializations().size() : 0;
        if (specs < 1 || specs > MAX_SPECIALIZATIONS) {
            problems.add("Choose from 1 to " + MAX_SPECIALIZATIONS + " specializations");
        }
        return problems;
    }

    /** Runs the broadcast after the publication is committed, off the request thread. */
    private void scheduleBroadcast(UUID orderId) {
        Runnable job = () -> broadcastExecutor.execute(() -> {
            try {
                broadcaster.broadcast(orderId);
            } catch (Exception e) {
                log.warn("New-order broadcast failed: orderId={}: {}", orderId, e.getMessage());
            }
        });
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    job.run();
                }
            });
        } else {
            job.run();
        }
    }

    private Order findOrder(UUID orderId) {
        // Row lock: publication and response mutations of one order are serialized
        return orderRepository
                .findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
    }

    private static void checkOwner(Order order, UUID userId) {
        if (!order.getCustomer().getId().equals(userId)) {
            throw new ForbiddenException("Access denied - you are not the owner of this order");
        }
    }
}
