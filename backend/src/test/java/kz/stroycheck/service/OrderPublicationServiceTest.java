package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import kz.stroycheck.config.ResponsesProperties;
import kz.stroycheck.dto.OrderDto;
import kz.stroycheck.entity.Milestone;
import kz.stroycheck.entity.NotificationState;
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
import kz.stroycheck.mapper.OrderMapper;
import kz.stroycheck.repository.MilestoneCriterionRepository;
import kz.stroycheck.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderPublicationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-25T10:00:00Z");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private MilestoneCriterionRepository criterionRepository;

    @Mock
    private OrderResponseService responseService;

    @Mock
    private NewOrderBroadcaster broadcaster;

    @Mock
    private NotificationService notificationService;

    @Mock
    private OrderMapper orderMapper;

    private final Clock clock = Clock.fixed(NOW, ZoneId.of("Asia/Almaty"));
    private final ResponsesProperties properties = new ResponsesProperties();
    /** Runs the broadcast immediately, so the test can check it. */
    private final Executor directExecutor = Runnable::run;

    private OrderPublicationService service;
    private final UUID orderId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private User customer;
    private Order order;
    private final OrderDto dto = new OrderDto(
            null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, List.of(), 1,
            List.of(), null, null, null);

    @BeforeEach
    void setUp() {
        service = new OrderPublicationService(
                orderRepository,
                criterionRepository,
                responseService,
                broadcaster,
                notificationService,
                orderMapper,
                properties,
                clock,
                directExecutor);
        customer = User.builder().role(UserRole.CUSTOMER).fullName("Айгерим").build();
        customer.setId(customerId);
        order = Order.builder()
                .customer(customer)
                .title("Ремонт")
                .status(OrderStatus.DRAFT)
                .totalAmount(1000L)
                .specializations(new ArrayList<>(List.of(Specialization.TILING)))
                .milestones(new ArrayList<>())
                .build();
        order.setId(orderId);
        order.getMilestones().add(milestone(400L));
        order.getMilestones().add(milestone(600L));

        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(i -> i.getArgument(0));
        when(orderMapper.toDto(any(Order.class))).thenReturn(dto);
        when(criterionRepository.findMilestonesWithoutCriteria(orderId)).thenReturn(List.of());
    }

    private Milestone milestone(long amount) {
        Milestone m = Milestone.builder()
                .order(order)
                .title("M" + amount)
                .amount(amount)
                .build();
        m.setId(UUID.randomUUID());
        return m;
    }

    private String publishFailure() {
        BusinessException ex = assertThrows(BusinessException.class, () -> service.publish(orderId, customerId));
        assertEquals(ErrorCode.ORDER_NOT_PUBLISHABLE, ex.getErrorCode());
        assertEquals(OrderStatus.DRAFT, order.getStatus());
        verify(orderRepository, never()).save(any());
        return ex.getMessage();
    }

    // ── publish ──────────────────────────────────────────────────────────

    @Test
    void publish_SetsStatusAndPublicationPeriod() {
        OrderDto result = service.publish(orderId, customerId);

        assertEquals(0, result.responsesCount());
        assertEquals(OrderStatus.PUBLISHED, order.getStatus());
        assertEquals(OffsetDateTime.now(clock), order.getPublishedAt());
        assertEquals(OffsetDateTime.now(clock).plusDays(14), order.getPublicationExpiresAt());
    }

    @Test
    void publish_UsesConfiguredPublicationDays() {
        properties.setPublicationDays(3);

        service.publish(orderId, customerId);

        assertEquals(OffsetDateTime.now(clock).plusDays(3), order.getPublicationExpiresAt());
    }

    @Test
    void publish_unpublish_expire_LockTheOrderRow() {
        service.publish(orderId, customerId);
        service.unpublish(orderId, customerId);
        order.setPublicationExpiresAt(OffsetDateTime.now(clock).minusMinutes(1));
        order.setStatus(OrderStatus.PUBLISHED);
        service.expire(orderId);

        verify(orderRepository, org.mockito.Mockito.times(3)).findByIdForUpdate(orderId);
    }

    @Test
    void expire_NotifiesCustomerWithoutMentioningResponses() {
        order.setStatus(OrderStatus.PUBLISHED);
        order.setPublicationExpiresAt(OffsetDateTime.now(clock).minusMinutes(5));

        service.expire(orderId);

        verify(notificationService)
                .send(
                        eq(customerId),
                        eq(NotificationState.ORDER),
                        anyString(),
                        eq(
                                "Срок публикации заказа «Ремонт» истёк. Опубликуйте его снова или выберите бригаду из каталога."),
                        anyString());
    }

    @Test
    void publish_StartsBroadcastOffTheRequestPath() {
        service.publish(orderId, customerId);

        verify(broadcaster).broadcast(orderId);
    }

    @Test
    void publish_BroadcastFailureDoesNotBreakPublication() {
        when(broadcaster.broadcast(orderId)).thenThrow(new IllegalStateException("redis is down"));

        service.publish(orderId, customerId);

        assertEquals(OrderStatus.PUBLISHED, order.getStatus());
    }

    @Test
    void publish_BroadcastWaitsForCommitWhenInTransaction() {
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            service.publish(orderId, customerId);

            verify(broadcaster, never()).broadcast(any());
            List<org.springframework.transaction.support.TransactionSynchronization> syncs =
                    org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations();
            assertEquals(1, syncs.size());
            syncs.get(0).afterCommit();
            verify(broadcaster).broadcast(orderId);
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void publish_NoMilestones_Fails() {
        order.getMilestones().clear();

        assertTrue(publishFailure().contains("no milestones"));
    }

    @Test
    void publish_MilestoneSumDiffersFromTotal_Fails() {
        order.setTotalAmount(1500L);

        assertTrue(publishFailure().contains("add up to 1000"));
    }

    @Test
    void publish_MilestoneWithoutCriteria_Fails() {
        when(criterionRepository.findMilestonesWithoutCriteria(orderId)).thenReturn(List.of("M400"));

        assertTrue(publishFailure().contains("M400"));
    }

    @Test
    void publish_NoSpecializations_Fails() {
        order.setSpecializations(new ArrayList<>());

        assertTrue(publishFailure().contains("specializations"));
    }

    @Test
    void publish_ListsAllProblemsAtOnce() {
        order.setSpecializations(new ArrayList<>());
        order.setTotalAmount(1500L);

        String message = publishFailure();

        assertTrue(message.contains("add up to") && message.contains("specializations") && message.contains("; "));
    }

    @Test
    void publish_NotDraft_Fails() {
        order.setStatus(OrderStatus.PENDING_BRIGADE);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.publish(orderId, customerId));

        assertEquals(ErrorCode.ORDER_INVALID_STATUS_TRANSITION, ex.getErrorCode());
    }

    @Test
    void publish_DraftWithBrigade_Fails() {
        order.setBrigade(User.builder().role(UserRole.BRIGADE).build());

        BusinessException ex = assertThrows(BusinessException.class, () -> service.publish(orderId, customerId));

        assertEquals(ErrorCode.ORDER_INVALID_STATUS_TRANSITION, ex.getErrorCode());
    }

    @Test
    void publish_NotOwner_IsForbidden() {
        assertThrows(ForbiddenException.class, () -> service.publish(orderId, UUID.randomUUID()));
    }

    @Test
    void publish_WhenResponsesAreDisabled_IsNotFound() {
        properties.setEnabled(false);

        assertThrows(ResourceNotFoundException.class, () -> service.publish(orderId, customerId));
        assertEquals(OrderStatus.DRAFT, order.getStatus());
    }

    // ── unpublish ────────────────────────────────────────────────────────

    @Test
    void unpublish_ReturnsToDraftAndClosesResponses() {
        order.setStatus(OrderStatus.PUBLISHED);

        service.unpublish(orderId, customerId);

        assertEquals(OrderStatus.DRAFT, order.getStatus());
        verify(responseService).closeActive(eq(order), eq(OrderResponseStatus.CLOSED), anyString(), anyString());
    }

    @Test
    void unpublish_NotPublished_Fails() {
        BusinessException ex = assertThrows(BusinessException.class, () -> service.unpublish(orderId, customerId));

        assertEquals(ErrorCode.ORDER_INVALID_STATUS_TRANSITION, ex.getErrorCode());
        verify(responseService, never()).closeActive(any(), any(), any(), any());
    }

    @Test
    void unpublish_NotOwner_IsForbidden() {
        order.setStatus(OrderStatus.PUBLISHED);

        assertThrows(ForbiddenException.class, () -> service.unpublish(orderId, UUID.randomUUID()));
    }

    // ── expire ───────────────────────────────────────────────────────────

    @Test
    void expire_OverduePublication_ReturnsToDraftExpiresResponsesAndNotifiesCustomer() {
        order.setStatus(OrderStatus.PUBLISHED);
        order.setPublicationExpiresAt(OffsetDateTime.now(clock).minusMinutes(5));

        assertTrue(service.expire(orderId));

        assertEquals(OrderStatus.DRAFT, order.getStatus());
        verify(responseService).closeActive(eq(order), eq(OrderResponseStatus.EXPIRED), anyString(), eq(null));
        verify(notificationService)
                .send(eq(customerId), eq(NotificationState.ORDER), anyString(), anyString(), eq("/orders/" + orderId));
    }

    @Test
    void expire_NotYetExpired_DoesNothing() {
        order.setStatus(OrderStatus.PUBLISHED);
        order.setPublicationExpiresAt(OffsetDateTime.now(clock).plusHours(1));

        assertFalse(service.expire(orderId));

        assertEquals(OrderStatus.PUBLISHED, order.getStatus());
        verify(responseService, never()).closeActive(any(), any(), any(), any());
        verify(notificationService, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void expire_OrderAlreadyChosenOrCancelled_DoesNothing() {
        order.setStatus(OrderStatus.ACTIVE);
        order.setPublicationExpiresAt(OffsetDateTime.now(clock).minusDays(1));

        assertFalse(service.expire(orderId));

        assertEquals(OrderStatus.ACTIVE, order.getStatus());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void expire_UnknownOrder_ReturnsFalse() {
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.empty());

        assertFalse(service.expire(orderId));
        assertNull(order.getPublishedAt());
    }
}
