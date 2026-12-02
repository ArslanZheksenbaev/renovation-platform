package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.dto.AssignBrigadeRequest;
import kz.stroycheck.dto.CancelOrderRequest;
import kz.stroycheck.dto.CreateOrderRequest;
import kz.stroycheck.dto.OrderDto;
import kz.stroycheck.dto.OrderListDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.UpdateOrderRequest;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.Milestone;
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
import kz.stroycheck.mapper.OrderMapper;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.OrderResponseRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.OrderAccessChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private BrigadeRepository brigadeRepository;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private NotificationService notificationService;

    @Mock
    private kz.stroycheck.repository.StagePaymentRepository stagePaymentRepository;

    @Mock
    private MilestoneSplitService milestoneSplitService;

    @Mock
    private OrderResponseService orderResponseService;

    @Mock
    private OrderResponseRepository orderResponseRepository;

    @Mock
    private OrderChatService orderChatService;

    @Spy
    private Clock clock = Clock.fixed(Instant.parse("2026-11-25T10:00:00Z"), ZoneId.of("Asia/Almaty"));

    @InjectMocks
    private OrderService orderService;

    private User customer;
    private User brigade;
    private Order testOrder;
    private OrderDto mockOrderDto;
    private final UUID customerId = UUID.randomUUID();
    private final UUID brigadeId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        customer = User.builder().role(UserRole.CUSTOMER).build();
        customer.setId(customerId);
        brigade = User.builder().role(UserRole.BRIGADE).build();
        brigade.setId(brigadeId);

        testOrder = Order.builder()
                .customer(customer)
                .title("Test Order")
                .status(OrderStatus.DRAFT)
                .milestones(new ArrayList<>())
                .build();
        testOrder.setId(orderId);

        mockOrderDto = new OrderDto(
                orderId,
                customerId,
                null,
                null,
                null,
                "Test Order",
                null,
                null,
                null,
                1000L,
                OrderStatus.DRAFT,
                null,
                null,
                null,
                null,
                null,
                1,
                List.of(),
                null,
                null,
                null);
    }

    @Test
    void createOrder_Success() {
        // Arrange
        CreateOrderRequest request = new CreateOrderRequest("Test Order", "Desc", "Addr", "City", 1000L, null);
        when(userRepository.findById(customerId)).thenReturn(Optional.of(customer));
        when(orderRepository.save(any(Order.class))).thenAnswer(i -> {
            Order o = i.getArgument(0);
            o.setId(orderId);
            return o;
        });
        when(orderMapper.toDto(any(Order.class))).thenReturn(mockOrderDto);

        // Act
        OrderDto result = orderService.createOrder(customerId, request);

        // Assert
        assertNotNull(result);
        verify(orderRepository).save(any(Order.class));
    }

    @Test
    void getOrderById_Success() {
        // Arrange
        when(orderRepository.findByIdWithMilestones(orderId)).thenReturn(Optional.of(testOrder));
        doNothing().when(orderAccessChecker).checkAccess(testOrder, customerId);
        when(orderMapper.toDto(testOrder)).thenReturn(mockOrderDto);

        // Act
        OrderDto result = orderService.getOrderById(orderId, customerId);

        // Assert
        assertNotNull(result);
        assertEquals(orderId, result.id());
    }

    @Test
    void listOrders_Customer_Success() {
        // Arrange
        Page<Order> orderPage = new PageImpl<>(List.of(testOrder));
        when(orderRepository.findByCustomerIdOrderByCreatedAtDesc(eq(customerId), any(PageRequest.class)))
                .thenReturn(orderPage);
        OrderListDto listDto = new OrderListDto(
                orderId,
                "Test",
                "City",
                1000L,
                OrderStatus.DRAFT,
                "Customer",
                "Brigade",
                null,
                List.of(),
                null,
                null,
                null,
                null);
        when(orderMapper.toListDto(testOrder)).thenReturn(listDto);

        // Act
        PageResponse<OrderListDto> response = orderService.listOrders(customerId, "CUSTOMER", null, 0, 10);

        // Assert
        assertEquals(1, response.items().size());
        assertEquals(1, response.total());
    }

    @Test
    void updateOrder_Success() {
        // Arrange
        UpdateOrderRequest request = new UpdateOrderRequest("New Title", null, null, null, null, null);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(orderRepository.save(any(Order.class))).thenAnswer(i -> i.getArgument(0));
        when(orderMapper.toDto(any(Order.class))).thenReturn(mockOrderDto);

        // Act
        OrderDto result = orderService.updateOrder(orderId, customerId, request);

        // Assert
        assertNotNull(result);
        assertEquals("New Title", testOrder.getTitle());
    }

    @Test
    void updateOrder_Forbidden() {
        // Arrange
        UpdateOrderRequest request = new UpdateOrderRequest("New Title", null, null, null, null, null);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));

        // Act & Assert
        assertThrows(ForbiddenException.class, () -> orderService.updateOrder(orderId, UUID.randomUUID(), request));
    }

    @Test
    void assignBrigade_Success() {
        // Arrange
        AssignBrigadeRequest request = new AssignBrigadeRequest(brigadeId);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(userRepository.findById(brigadeId)).thenReturn(Optional.of(brigade));
        when(brigadeRepository.findByUserId(brigadeId))
                .thenReturn(
                        Optional.of(BrigadeProfile.builder().isVerified(true).build()));
        when(orderRepository.save(any(Order.class))).thenAnswer(i -> i.getArgument(0));
        when(orderMapper.toDto(any(Order.class))).thenReturn(mockOrderDto);

        // Act
        OrderDto result = orderService.assignBrigade(orderId, customerId, request);

        // Assert
        assertNotNull(result);
        assertEquals(OrderStatus.PENDING_BRIGADE, testOrder.getStatus());
        assertEquals(brigade, testOrder.getBrigade());
    }

    @Test
    void assignBrigade_FailsForUnverifiedBrigade() {
        AssignBrigadeRequest request = new AssignBrigadeRequest(brigadeId);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(userRepository.findById(brigadeId)).thenReturn(Optional.of(brigade));
        when(brigadeRepository.findByUserId(brigadeId))
                .thenReturn(
                        Optional.of(BrigadeProfile.builder().isVerified(false).build()));

        BusinessException ex =
                assertThrows(BusinessException.class, () -> orderService.assignBrigade(orderId, customerId, request));

        assertEquals(ErrorCode.BRIGADE_NOT_VERIFIED, ex.getErrorCode());
        assertNull(testOrder.getBrigade());
        verify(orderRepository, never()).save(any(Order.class));
        verifyNoInteractions(notificationService);
    }

    @Test
    void assignBrigade_FailsForBrigadeWithoutProfile() {
        AssignBrigadeRequest request = new AssignBrigadeRequest(brigadeId);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(userRepository.findById(brigadeId)).thenReturn(Optional.of(brigade));
        when(brigadeRepository.findByUserId(brigadeId)).thenReturn(Optional.empty());

        BusinessException ex =
                assertThrows(BusinessException.class, () -> orderService.assignBrigade(orderId, customerId, request));

        assertEquals(ErrorCode.BRIGADE_NOT_VERIFIED, ex.getErrorCode());
    }

    @Test
    void acceptOrder_Success() {
        // Arrange
        testOrder.setStatus(OrderStatus.PENDING_BRIGADE);
        testOrder.setBrigade(brigade);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(orderRepository.save(any(Order.class))).thenAnswer(i -> i.getArgument(0));
        when(orderMapper.toDto(any(Order.class))).thenReturn(mockOrderDto);

        // Act
        OrderDto result = orderService.acceptOrder(orderId, brigadeId, testOrder.getMilestonesRevision());

        // Assert
        assertNotNull(result);
        assertEquals(OrderStatus.ACTIVE, testOrder.getStatus());
        // K-2: the start time comes from the injected clock
        assertEquals(OffsetDateTime.now(clock), testOrder.getStartedAt());
        verify(milestoneSplitService).closePending(orderId, kz.stroycheck.entity.SplitProposalStatus.WITHDRAWN);
    }

    @Test
    void acceptOrder_FailsWhenMilestonesChangedSinceBrigadeSawThem() {
        testOrder.setStatus(OrderStatus.PENDING_BRIGADE);
        testOrder.setBrigade(brigade);
        testOrder.setMilestonesRevision(3);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));

        BusinessException ex =
                assertThrows(BusinessException.class, () -> orderService.acceptOrder(orderId, brigadeId, 2));

        assertEquals(ErrorCode.ORDER_MILESTONES_CHANGED, ex.getErrorCode());
        assertEquals(OrderStatus.PENDING_BRIGADE, testOrder.getStatus());
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void cancelOrder_Success() {
        // Arrange
        CancelOrderRequest request = new CancelOrderRequest("Reason");
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(testOrder));
        when(orderRepository.save(any(Order.class))).thenAnswer(i -> i.getArgument(0));
        when(orderMapper.toDto(any(Order.class))).thenReturn(mockOrderDto);

        // Act
        OrderDto result = orderService.cancelOrder(orderId, customerId, request);

        // Assert
        assertNotNull(result);
        assertEquals(OrderStatus.CANCELLED, testOrder.getStatus());
        assertEquals("Reason", testOrder.getCancellationReason());
    }

    @Test
    void cancelOrder_Published_ClosesActiveResponses() {
        testOrder.setStatus(OrderStatus.PUBLISHED);
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(testOrder));
        when(orderRepository.save(any(Order.class))).thenAnswer(i -> i.getArgument(0));
        when(orderMapper.toDto(any(Order.class))).thenReturn(mockOrderDto);

        orderService.cancelOrder(orderId, customerId, new CancelOrderRequest("Reason"));

        assertEquals(OrderStatus.CANCELLED, testOrder.getStatus());
        assertEquals(OffsetDateTime.now(clock), testOrder.getCancelledAt());
        verify(orderRepository).findByIdForUpdate(orderId);
        verify(orderResponseService)
                .closeActive(eq(testOrder), eq(OrderResponseStatus.CLOSED), anyString(), anyString());
    }

    @Test
    void cancelOrder_NotPublished_DoesNotTouchResponses() {
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(testOrder));
        when(orderRepository.save(any(Order.class))).thenAnswer(i -> i.getArgument(0));
        when(orderMapper.toDto(any(Order.class))).thenReturn(mockOrderDto);

        orderService.cancelOrder(orderId, customerId, null);

        verifyNoInteractions(orderResponseService);
    }

    @Test
    void updateOrder_PublishedOrderCannotBeEdited() {
        testOrder.setStatus(OrderStatus.PUBLISHED);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> orderService.updateOrder(
                        orderId, customerId, new UpdateOrderRequest("T", null, null, null, null, null)));

        assertEquals(ErrorCode.ORDER_INVALID_STATUS_TRANSITION, ex.getErrorCode());
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void updateOrder_SetsSpecializationsWithoutDuplicates() {
        UpdateOrderRequest request = new UpdateOrderRequest(
                null,
                null,
                null,
                null,
                null,
                List.of(Specialization.TILING, Specialization.TILING, Specialization.PLUMBING));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(orderRepository.save(any(Order.class))).thenAnswer(i -> i.getArgument(0));
        when(orderMapper.toDto(any(Order.class))).thenReturn(mockOrderDto);

        orderService.updateOrder(orderId, customerId, request);

        assertEquals(List.of(Specialization.TILING, Specialization.PLUMBING), testOrder.getSpecializations());
    }

    @Test
    void createOrder_StoresSpecializations() {
        CreateOrderRequest request =
                new CreateOrderRequest("Test Order", "Desc", "Addr", "City", 1000L, List.of(Specialization.ELECTRICAL));
        when(userRepository.findById(customerId)).thenReturn(Optional.of(customer));
        when(orderRepository.save(any(Order.class))).thenAnswer(i -> i.getArgument(0));
        when(orderMapper.toDto(any(Order.class))).thenReturn(mockOrderDto);

        orderService.createOrder(customerId, request);

        org.mockito.ArgumentCaptor<Order> captor = org.mockito.ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(captor.capture());
        assertEquals(List.of(Specialization.ELECTRICAL), captor.getValue().getSpecializations());
    }

    @Test
    void getOrderById_PublishedOwnerSeesResponsesCount() {
        testOrder.setStatus(OrderStatus.PUBLISHED);
        when(orderRepository.findByIdWithMilestones(orderId)).thenReturn(Optional.of(testOrder));
        when(orderMapper.toDto(testOrder)).thenReturn(mockOrderDto);
        when(orderResponseRepository.countByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING))
                .thenReturn(3L);

        OrderDto result = orderService.getOrderById(orderId, customerId);

        assertEquals(3, result.responsesCount());
    }

    @Test
    void getOrderById_PublishedOrderIsHiddenFromOtherUsers() {
        testOrder.setStatus(OrderStatus.PUBLISHED);
        when(orderRepository.findByIdWithMilestones(orderId)).thenReturn(Optional.of(testOrder));
        UUID stranger = UUID.randomUUID();
        doThrow(new ForbiddenException("no")).when(orderAccessChecker).checkAccess(testOrder, stranger);

        assertThrows(ForbiddenException.class, () -> orderService.getOrderById(orderId, stranger));
        verifyNoInteractions(orderMapper);
    }

    @Test
    void listOrders_CustomerSeesResponsesCountOfPublishedOrders() {
        testOrder.setStatus(OrderStatus.PUBLISHED);
        Page<Order> orderPage = new PageImpl<>(List.of(testOrder));
        when(orderRepository.findByCustomerIdOrderByCreatedAtDesc(eq(customerId), any(PageRequest.class)))
                .thenReturn(orderPage);
        OrderListDto listDto = new OrderListDto(
                orderId,
                "Test",
                "City",
                1000L,
                OrderStatus.PUBLISHED,
                "Customer",
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null);
        when(orderMapper.toListDto(testOrder)).thenReturn(listDto);
        when(orderResponseRepository.countPendingByOrderIds(List.of(orderId)))
                .thenReturn(List.<Object[]>of(new Object[] {orderId, 2L}));

        PageResponse<OrderListDto> response = orderService.listOrders(customerId, "CUSTOMER", null, 0, 10);

        assertEquals(2, response.items().get(0).responsesCount());
    }

    @Test
    void listOrders_FillsUnreadMessagesOnlyForOrdersWithBrigade() {
        Order withBrigade = Order.builder()
                .customer(customer)
                .brigade(brigade)
                .title("B")
                .status(OrderStatus.ACTIVE)
                .build();
        UUID withBrigadeId = UUID.randomUUID();
        withBrigade.setId(withBrigadeId);
        when(orderRepository.findByCustomerIdOrderByCreatedAtDesc(eq(customerId), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(testOrder, withBrigade)));
        when(orderMapper.toListDto(testOrder)).thenReturn(listDto(orderId, OrderStatus.DRAFT));
        when(orderMapper.toListDto(withBrigade)).thenReturn(listDto(withBrigadeId, OrderStatus.ACTIVE));
        when(orderChatService.countUnread(customerId, java.util.Set.of(withBrigadeId)))
                .thenReturn(Map.of(withBrigadeId, 3));

        PageResponse<OrderListDto> response = orderService.listOrders(customerId, "CUSTOMER", null, 0, 10);

        assertNull(response.items().get(0).unreadMessages());
        assertEquals(3, response.items().get(1).unreadMessages());
        verify(orderChatService, times(1)).countUnread(any(), any());
    }

    @Test
    void listOrders_AdminHasNoUnreadMessages() {
        when(orderRepository.findByCustomerIdOrderByCreatedAtDesc(any(), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of()));

        orderService.listOrders(UUID.randomUUID(), "ADMIN", null, 0, 10);

        verifyNoInteractions(orderChatService);
    }

    private OrderListDto listDto(UUID id, OrderStatus status) {
        return new OrderListDto(id, "T", "City", 1L, status, "C", null, null, List.of(), null, null, null, null);
    }

    @Test
    void cancelOrder_FailsIfMilestoneConfirmed() {
        // Arrange
        Milestone milestone =
                Milestone.builder().status(MilestoneStatus.CONFIRMED).build();
        testOrder.getMilestones().add(milestone);
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(testOrder));

        // Act & Assert
        BusinessException ex =
                assertThrows(BusinessException.class, () -> orderService.cancelOrder(orderId, customerId, null));
        assertEquals(ErrorCode.ORDER_CANNOT_CANCEL, ex.getErrorCode());
    }

    @Test
    void checkAndCompleteOrder_Success() {
        // Arrange
        Milestone milestone =
                Milestone.builder().status(MilestoneStatus.CONFIRMED).build();
        testOrder.setStatus(OrderStatus.IN_PROGRESS);
        testOrder.getMilestones().add(milestone);
        testOrder.setBrigade(brigade);

        when(orderRepository.findByIdWithMilestones(orderId)).thenReturn(Optional.of(testOrder));
        when(stagePaymentRepository.countByOrderIdAndStatus(orderId, kz.stroycheck.entity.StagePaymentStatus.CONFIRMED))
                .thenReturn(1L);
        BrigadeProfile profile = BrigadeProfile.builder().totalOrders(0).build();
        when(brigadeRepository.findByUserId(brigadeId)).thenReturn(Optional.of(profile));

        // Act
        orderService.checkAndCompleteOrder(orderId);

        // Assert
        assertEquals(OrderStatus.COMPLETED, testOrder.getStatus());
        verify(orderRepository).save(testOrder);
        assertEquals(1, profile.getTotalOrders());
        verify(brigadeRepository).save(profile);
    }

    @Test
    void checkAndCompleteOrder_NotCompleted_WhenPaymentsNotConfirmed() {
        Milestone milestone =
                Milestone.builder().status(MilestoneStatus.CONFIRMED).build();
        testOrder.setStatus(OrderStatus.IN_PROGRESS);
        testOrder.getMilestones().add(milestone);

        when(orderRepository.findByIdWithMilestones(orderId)).thenReturn(Optional.of(testOrder));
        when(stagePaymentRepository.countByOrderIdAndStatus(orderId, kz.stroycheck.entity.StagePaymentStatus.CONFIRMED))
                .thenReturn(0L);

        orderService.checkAndCompleteOrder(orderId);

        assertEquals(OrderStatus.IN_PROGRESS, testOrder.getStatus());
        verify(orderRepository, never()).save(any());
    }
}
