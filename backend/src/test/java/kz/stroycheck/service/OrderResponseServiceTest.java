package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.MilestoneSplitProperties;
import kz.stroycheck.config.ResponsesProperties;
import kz.stroycheck.dto.CreateOrderResponseRequest;
import kz.stroycheck.dto.OrderDto;
import kz.stroycheck.dto.OrderResponseDto;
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
import kz.stroycheck.entity.StagePayment;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.mapper.OrderMapper;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.OrderResponseRepository;
import kz.stroycheck.repository.StagePaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderResponseServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-25T10:00:00Z");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderResponseRepository responseRepository;

    @Mock
    private BrigadeRepository brigadeRepository;

    @Mock
    private StagePaymentRepository stagePaymentRepository;

    @Mock
    private NotificationService notificationService;

    @Mock
    private OrderResponseAssembler assembler;

    @Mock
    private OrderMapper orderMapper;

    private final Clock clock = Clock.fixed(NOW, ZoneId.of("Asia/Almaty"));
    private final ResponsesProperties properties = new ResponsesProperties();
    private OrderResponseService service;

    private final UUID orderId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final UUID brigadeId = UUID.randomUUID();
    private User customer;
    private User brigade;
    private BrigadeProfile profile;
    private Order order;
    private Milestone m1;
    private Milestone m2;
    private Milestone m3;
    private final OrderResponseDto dto = mock(OrderResponseDto.class);

    @BeforeEach
    void setUp() {
        service = new OrderResponseService(
                orderRepository,
                responseRepository,
                brigadeRepository,
                stagePaymentRepository,
                new MilestoneSplitPolicy(new MilestoneSplitProperties()),
                notificationService,
                assembler,
                orderMapper,
                properties,
                clock);

        customer = User.builder()
                .role(UserRole.CUSTOMER)
                .fullName("Айгерим Заказчик")
                .build();
        customer.setId(customerId);
        brigade = User.builder().role(UserRole.BRIGADE).fullName("Мастер Строй").build();
        brigade.setId(brigadeId);
        profile = BrigadeProfile.builder().user(brigade).isVerified(true).build();

        order = Order.builder()
                .customer(customer)
                .title("Ремонт")
                .status(OrderStatus.PUBLISHED)
                .totalAmount(1000L)
                .milestonesRevision(2)
                .publishedAt(OffsetDateTime.now(clock).minusDays(1))
                .publicationExpiresAt(OffsetDateTime.now(clock).plusDays(13))
                .milestones(new ArrayList<>())
                .build();
        order.setId(orderId);
        m1 = milestone("Демонтаж", 200L, 0, LocalDate.of(2026, 12, 10));
        m2 = milestone("Основные работы", 400L, 1, LocalDate.of(2027, 1, 20));
        m3 = milestone("Финиш", 400L, 2, LocalDate.of(2027, 2, 10));

        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(i -> i.getArgument(0));
        when(brigadeRepository.findByUserId(brigadeId)).thenReturn(Optional.of(profile));
        when(responseRepository.save(any(OrderResponse.class))).thenAnswer(i -> {
            OrderResponse r = i.getArgument(0);
            if (r.getId() == null) {
                r.setId(UUID.randomUUID());
            }
            return r;
        });
        when(assembler.toDto(any(OrderResponse.class))).thenReturn(dto);
        when(orderMapper.toDto(any(Order.class))).thenReturn(mock(OrderDto.class));
        when(responseRepository.findFirstByOrderIdAndBrigadeIdAndStatus(
                        orderId, brigadeId, OrderResponseStatus.PENDING))
                .thenReturn(Optional.empty());
    }

    private Milestone milestone(String title, long amount, int sortOrder, LocalDate dueDate) {
        Milestone m = Milestone.builder()
                .order(order)
                .title(title)
                .amount(amount)
                .sortOrder(sortOrder)
                .dueDate(dueDate)
                .build();
        m.setId(UUID.randomUUID());
        order.getMilestones().add(m);
        return m;
    }

    private CreateOrderResponseRequest agree(int revision) {
        return new CreateOrderResponseRequest(revision, null, "Готовы начать в декабре");
    }

    private CreateOrderResponseRequest own(int revision, long a1, long a2, long a3) {
        return new CreateOrderResponseRequest(
                revision,
                List.of(
                        new SplitProposalItemRequest(m1.getId(), a1, null),
                        new SplitProposalItemRequest(m2.getId(), a2, LocalDate.of(2027, 1, 30)),
                        new SplitProposalItemRequest(m3.getId(), a3, null)),
                null);
    }

    private OrderResponse pending(int baseRevision, List<Map<String, String>> items) {
        OrderResponse r = OrderResponse.builder()
                .order(order)
                .brigade(brigade)
                .baseRevision(baseRevision)
                .items(items)
                .build();
        r.setId(UUID.randomUUID());
        when(responseRepository.findByIdAndOrderId(r.getId(), orderId)).thenReturn(Optional.of(r));
        return r;
    }

    private List<Map<String, String>> snapshot(long a1, long a2, long a3) {
        return List.of(
                MilestoneSplitService.snapshot(m1, new SplitProposalItemRequest(m1.getId(), a1, null)),
                MilestoneSplitService.snapshot(
                        m2, new SplitProposalItemRequest(m2.getId(), a2, LocalDate.of(2027, 1, 30))),
                MilestoneSplitService.snapshot(m3, new SplitProposalItemRequest(m3.getId(), a3, null)));
    }

    // ── submit ───────────────────────────────────────────────────────────

    @Test
    void submit_AgreeWithCustomerSplit_CreatesResponseWithoutItemsAndNotifiesCustomer() {
        OrderResponseDto result = service.submit(orderId, brigadeId, agree(2));

        assertSame(dto, result);
        org.mockito.ArgumentCaptor<OrderResponse> captor = org.mockito.ArgumentCaptor.forClass(OrderResponse.class);
        verify(responseRepository).save(captor.capture());
        OrderResponse saved = captor.getValue();
        assertNull(saved.getItems());
        assertEquals(2, saved.getBaseRevision());
        assertEquals(OrderResponseStatus.PENDING, saved.getStatus());
        assertEquals("Готовы начать в декабре", saved.getComment());
        assertEquals(brigade, saved.getBrigade());
        verify(notificationService)
                .send(
                        eq(customerId),
                        eq(NotificationState.ORDER),
                        eq("Новый отклик на заказ"),
                        anyString(),
                        eq("/orders/" + orderId));
    }

    @Test
    void submit_OwnSplit_StoresSnapshotOfAllMilestones() {
        service.submit(orderId, brigadeId, own(2, 150, 500, 350));

        org.mockito.ArgumentCaptor<OrderResponse> captor = org.mockito.ArgumentCaptor.forClass(OrderResponse.class);
        verify(responseRepository).save(captor.capture());
        List<Map<String, String>> items = captor.getValue().getItems();
        assertEquals(3, items.size());
        assertEquals("150", items.get(0).get(MilestoneSplitProposal.KEY_AMOUNT));
        assertEquals("200", items.get(0).get(MilestoneSplitProposal.KEY_OLD_AMOUNT));
        assertEquals("2027-01-30", items.get(1).get(MilestoneSplitProposal.KEY_DUE_DATE));
        assertEquals("2027-01-20", items.get(1).get(MilestoneSplitProposal.KEY_OLD_DUE_DATE));
    }

    @Test
    void submit_ItemsEqualToCurrentSplit_SavedAsAgreement() {
        CreateOrderResponseRequest same = new CreateOrderResponseRequest(
                2,
                List.of(
                        new SplitProposalItemRequest(m1.getId(), 200L, null),
                        new SplitProposalItemRequest(m2.getId(), 400L, LocalDate.of(2027, 1, 20)),
                        new SplitProposalItemRequest(m3.getId(), 400L, null)),
                null);

        service.submit(orderId, brigadeId, same);

        org.mockito.ArgumentCaptor<OrderResponse> captor = org.mockito.ArgumentCaptor.forClass(OrderResponse.class);
        verify(responseRepository).save(captor.capture());
        assertNull(captor.getValue().getItems());
    }

    @Test
    void submit_SecondTime_UpdatesActiveResponseAndNotifiesAboutUpdate() {
        OrderResponse existing = pending(1, null);
        when(responseRepository.findFirstByOrderIdAndBrigadeIdAndStatus(
                        orderId, brigadeId, OrderResponseStatus.PENDING))
                .thenReturn(Optional.of(existing));

        service.submit(orderId, brigadeId, own(2, 150, 500, 350));

        assertEquals(2, existing.getBaseRevision());
        assertEquals(3, existing.getItems().size());
        verify(responseRepository).save(existing);
        verify(notificationService)
                .send(
                        eq(customerId),
                        eq(NotificationState.ORDER),
                        eq("Бригада обновила отклик"),
                        anyString(),
                        anyString());
        // an update does not count against the limits
        verify(responseRepository, never()).countByOrderIdAndStatus(any(), any());
        verify(responseRepository, never()).countByBrigadeIdAndStatus(any(), any());
    }

    @Test
    void submit_AmountDifferentFromOrderTotal_Fails() {
        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.submit(orderId, brigadeId, own(2, 200, 500, 350)));

        assertEquals(ErrorCode.ORDER_AMOUNT_MISMATCH, ex.getErrorCode());
        verify(responseRepository, never()).save(any());
    }

    @Test
    void submit_ShareAboveLimit_Fails() {
        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.submit(orderId, brigadeId, own(2, 100, 700, 200)));

        assertEquals(ErrorCode.MILESTONE_SPLIT_UNBALANCED, ex.getErrorCode());
    }

    @Test
    void submit_MilestoneMissingFromItems_Fails() {
        CreateOrderResponseRequest partial = new CreateOrderResponseRequest(
                2,
                List.of(
                        new SplitProposalItemRequest(m1.getId(), 500L, null),
                        new SplitProposalItemRequest(m2.getId(), 500L, null)),
                null);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.submit(orderId, brigadeId, partial));

        assertEquals(ErrorCode.SPLIT_PROPOSAL_INVALID, ex.getErrorCode());
    }

    @Test
    void submit_StaleBaseRevision_Fails() {
        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.submit(orderId, brigadeId, agree(1)));

        assertEquals(ErrorCode.ORDER_MILESTONES_CHANGED, ex.getErrorCode());
        verify(responseRepository, never()).save(any());
    }

    @Test
    void submit_UnverifiedBrigade_Fails() {
        profile.setIsVerified(false);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.submit(orderId, brigadeId, agree(2)));

        assertEquals(ErrorCode.BRIGADE_NOT_VERIFIED, ex.getErrorCode());
    }

    @Test
    void submit_BrigadeWithoutProfile_Fails() {
        when(brigadeRepository.findByUserId(brigadeId)).thenReturn(Optional.empty());

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.submit(orderId, brigadeId, agree(2)));

        assertEquals(ErrorCode.BRIGADE_NOT_VERIFIED, ex.getErrorCode());
    }

    @Test
    void submit_OwnOrder_IsForbidden() {
        assertThrows(ForbiddenException.class, () -> service.submit(orderId, customerId, agree(2)));
    }

    @Test
    void submit_OrderNotPublished_Fails() {
        order.setStatus(OrderStatus.DRAFT);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.submit(orderId, brigadeId, agree(2)));

        assertEquals(ErrorCode.ORDER_INVALID_STATUS_TRANSITION, ex.getErrorCode());
    }

    @Test
    void submit_PublicationPeriodPassed_Fails() {
        order.setPublicationExpiresAt(OffsetDateTime.now(clock).minusMinutes(1));

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.submit(orderId, brigadeId, agree(2)));

        assertEquals(ErrorCode.ORDER_INVALID_STATUS_TRANSITION, ex.getErrorCode());
    }

    @Test
    void submit_OrderLimitReached_Fails() {
        when(responseRepository.countByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING))
                .thenReturn(15L);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.submit(orderId, brigadeId, agree(2)));

        assertEquals(ErrorCode.ORDER_RESPONSES_LIMIT, ex.getErrorCode());
        verify(responseRepository, never()).save(any());
    }

    @Test
    void submit_OrderWithFourteenResponses_StillAccepts() {
        when(responseRepository.countByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING))
                .thenReturn(14L);

        service.submit(orderId, brigadeId, agree(2));

        verify(responseRepository).save(any(OrderResponse.class));
    }

    @Test
    void submit_BrigadeLimitReached_Fails() {
        when(responseRepository.countByBrigadeIdAndStatus(brigadeId, OrderResponseStatus.PENDING))
                .thenReturn(20L);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.submit(orderId, brigadeId, agree(2)));

        assertEquals(ErrorCode.RESPONSE_LIMIT_REACHED, ex.getErrorCode());
    }

    @Test
    void submit_AfterRejectionInThisPublication_Fails() {
        when(responseRepository.existsRejectedSince(orderId, brigadeId, order.getPublishedAt()))
                .thenReturn(true);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.submit(orderId, brigadeId, agree(2)));

        assertEquals(ErrorCode.RESPONSE_REJECTED_BEFORE, ex.getErrorCode());
    }

    @Test
    void submit_WhenResponsesAreDisabled_IsNotFound() {
        properties.setEnabled(false);

        assertThrows(ResourceNotFoundException.class, () -> service.submit(orderId, brigadeId, agree(2)));
        verify(orderRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void submit_LocksTheOrderRowFirst() {
        service.submit(orderId, brigadeId, agree(2));

        verify(orderRepository).findByIdForUpdate(orderId);
    }

    // ── withdraw ─────────────────────────────────────────────────────────

    @Test
    void withdraw_ActiveResponse_BecomesWithdrawnAndCustomerIsNotified() {
        OrderResponse r = pending(2, null);
        when(responseRepository.findFirstByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, brigadeId))
                .thenReturn(Optional.of(r));

        service.withdraw(orderId, brigadeId);

        assertEquals(OrderResponseStatus.WITHDRAWN, r.getStatus());
        assertEquals(OffsetDateTime.now(clock), r.getDecidedAt());
        verify(notificationService)
                .send(
                        eq(customerId),
                        eq(NotificationState.ORDER),
                        eq("Бригада отозвала отклик"),
                        anyString(),
                        anyString());
    }

    @Test
    void withdraw_LocksTheOrderBeforeReadingTheResponse() {
        OrderResponse r = pending(2, null);
        when(responseRepository.findFirstByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, brigadeId))
                .thenReturn(Optional.of(r));

        service.withdraw(orderId, brigadeId);

        org.mockito.InOrder inOrder = org.mockito.Mockito.inOrder(orderRepository, responseRepository);
        inOrder.verify(orderRepository).findByIdForUpdate(orderId);
        inOrder.verify(responseRepository).findFirstByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, brigadeId);
    }

    @Test
    void withdraw_NoResponse_IsNotFound() {
        when(responseRepository.findFirstByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, brigadeId))
                .thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.withdraw(orderId, brigadeId));
    }

    @Test
    void withdraw_AlreadySelected_Fails() {
        OrderResponse r = pending(2, null);
        r.setStatus(OrderResponseStatus.SELECTED);
        when(responseRepository.findFirstByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, brigadeId))
                .thenReturn(Optional.of(r));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.withdraw(orderId, brigadeId));

        assertEquals(ErrorCode.RESPONSE_NOT_PENDING, ex.getErrorCode());
    }

    // ── reject ───────────────────────────────────────────────────────────

    @Test
    void reject_SetsReasonAndNotifiesBrigade() {
        OrderResponse r = pending(2, null);

        service.reject(orderId, r.getId(), customerId, new RejectOrderResponseRequest("Дорого"));

        assertEquals(OrderResponseStatus.REJECTED, r.getStatus());
        assertEquals("Дорого", r.getDecisionReason());
        assertEquals(OffsetDateTime.now(clock), r.getDecidedAt());
        verify(notificationService)
                .send(eq(brigadeId), eq(NotificationState.ORDER), eq("Отклик отклонён"), anyString(), eq("/responses"));
    }

    @Test
    void reject_LocksTheOrderRow() {
        OrderResponse r = pending(2, null);

        service.reject(orderId, r.getId(), customerId, null);

        verify(orderRepository).findByIdForUpdate(orderId);
    }

    @Test
    void reject_WithoutBody_Works() {
        OrderResponse r = pending(2, null);

        service.reject(orderId, r.getId(), customerId, null);

        assertEquals(OrderResponseStatus.REJECTED, r.getStatus());
        assertNull(r.getDecisionReason());
    }

    @Test
    void reject_NotOwner_IsForbidden() {
        OrderResponse r = pending(2, null);

        assertThrows(ForbiddenException.class, () -> service.reject(orderId, r.getId(), UUID.randomUUID(), null));
    }

    @Test
    void reject_AlreadyDecided_Fails() {
        OrderResponse r = pending(2, null);
        r.setStatus(OrderResponseStatus.WITHDRAWN);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.reject(orderId, r.getId(), customerId, null));

        assertEquals(ErrorCode.RESPONSE_NOT_PENDING, ex.getErrorCode());
    }

    @Test
    void reject_UnknownResponse_IsNotFound() {
        UUID unknown = UUID.randomUUID();
        when(responseRepository.findByIdAndOrderId(unknown, orderId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.reject(orderId, unknown, customerId, null));
    }

    // ── select ───────────────────────────────────────────────────────────

    @Test
    void select_AgreementKeepsMilestonesAndRevision_AssignsBrigadeAndActivatesOrder() {
        OrderResponse r = pending(2, null);
        OrderResponse other = pendingOf(UUID.randomUUID());
        when(responseRepository.findByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING))
                .thenReturn(List.of(other));

        service.select(orderId, r.getId(), customerId);

        assertEquals(OrderStatus.ACTIVE, order.getStatus());
        assertEquals(brigade, order.getBrigade());
        assertEquals(OffsetDateTime.now(clock), order.getStartedAt());
        assertEquals(2, order.getMilestonesRevision());
        assertEquals(200L, m1.getAmount());
        assertEquals(OrderResponseStatus.SELECTED, r.getStatus());
        assertEquals(OffsetDateTime.now(clock), r.getDecidedAt());
    }

    @Test
    void select_OwnSplit_AppliesAmountsDueDatesPaymentsAndBumpsRevision() {
        OrderResponse r = pending(2, snapshot(150, 500, 350));
        StagePayment p2 = StagePayment.builder().amount(BigDecimal.valueOf(400)).build();
        when(stagePaymentRepository.findByMilestoneId(m2.getId())).thenReturn(Optional.of(p2));

        service.select(orderId, r.getId(), customerId);

        assertEquals(150L, m1.getAmount());
        assertEquals(500L, m2.getAmount());
        assertEquals(350L, m3.getAmount());
        assertEquals(new BigDecimal("15.00"), m1.getPercentOfTotal());
        assertEquals(new BigDecimal("50.00"), m2.getPercentOfTotal());
        assertEquals(LocalDate.of(2027, 1, 30), m2.getDueDate());
        assertEquals(LocalDate.of(2026, 12, 10), m1.getDueDate());
        assertEquals(BigDecimal.valueOf(500), p2.getAmount());
        assertEquals(3, order.getMilestonesRevision());
        assertEquals(OrderStatus.ACTIVE, order.getStatus());
        assertEquals(brigade, order.getBrigade());
    }

    @Test
    void select_ClosesOtherResponsesAndNotifiesEveryone() {
        OrderResponse r = pending(2, null);
        UUID otherBrigadeId = UUID.randomUUID();
        OrderResponse other = pendingOf(otherBrigadeId);
        when(responseRepository.findByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING))
                .thenReturn(List.of(other));

        service.select(orderId, r.getId(), customerId);

        assertEquals(OrderResponseStatus.CLOSED, other.getStatus());
        assertEquals(OrderResponseService.CLOSED_OTHER_BRIGADE, other.getDecisionReason());
        verify(notificationService)
                .send(
                        eq(brigadeId),
                        eq(NotificationState.ORDER),
                        eq("Вас выбрали исполнителем"),
                        anyString(),
                        eq("/orders/" + orderId));
        verify(notificationService)
                .send(
                        eq(otherBrigadeId),
                        eq(NotificationState.ORDER),
                        eq("Заказ закрыт"),
                        anyString(),
                        eq("/responses"));
    }

    @Test
    void select_LocksTheOrderRow() {
        OrderResponse r = pending(2, null);

        service.select(orderId, r.getId(), customerId);

        verify(orderRepository).findByIdForUpdate(orderId);
    }

    @Test
    void select_PublicationExpired_Fails() {
        OrderResponse r = pending(2, null);
        order.setPublicationExpiresAt(OffsetDateTime.now(clock).minusMinutes(1));

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.select(orderId, r.getId(), customerId));

        assertEquals(ErrorCode.ORDER_INVALID_STATUS_TRANSITION, ex.getErrorCode());
        assertEquals("The publication has expired", ex.getMessage());
        assertEquals(OrderStatus.PUBLISHED, order.getStatus());
        assertEquals(OrderResponseStatus.PENDING, r.getStatus());
    }

    @Test
    void select_StaleResponse_Fails() {
        OrderResponse r = pending(1, null);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.select(orderId, r.getId(), customerId));

        assertEquals(ErrorCode.ORDER_MILESTONES_CHANGED, ex.getErrorCode());
        assertEquals(OrderStatus.PUBLISHED, order.getStatus());
        assertEquals(OrderResponseStatus.PENDING, r.getStatus());
    }

    @Test
    void select_WithdrawnResponse_Fails() {
        OrderResponse r = pending(2, null);
        r.setStatus(OrderResponseStatus.WITHDRAWN);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.select(orderId, r.getId(), customerId));

        assertEquals(ErrorCode.RESPONSE_NOT_PENDING, ex.getErrorCode());
        assertEquals(OrderStatus.PUBLISHED, order.getStatus());
    }

    @Test
    void select_SecondTime_FindsResponseAlreadySelected() {
        OrderResponse r = pending(2, null);
        service.select(orderId, r.getId(), customerId);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.select(orderId, r.getId(), customerId));

        assertEquals(ErrorCode.RESPONSE_NOT_PENDING, ex.getErrorCode());
    }

    @Test
    void select_BrigadeNoLongerVerified_Fails() {
        OrderResponse r = pending(2, null);
        profile.setIsVerified(false);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.select(orderId, r.getId(), customerId));

        assertEquals(ErrorCode.BRIGADE_NOT_VERIFIED, ex.getErrorCode());
        assertNull(order.getBrigade());
    }

    @Test
    void select_OrderNotPublished_Fails() {
        OrderResponse r = pending(2, null);
        order.setStatus(OrderStatus.DRAFT);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.select(orderId, r.getId(), customerId));

        assertEquals(ErrorCode.ORDER_INVALID_STATUS_TRANSITION, ex.getErrorCode());
    }

    @Test
    void select_NotOwner_IsForbidden() {
        OrderResponse r = pending(2, null);

        assertThrows(ForbiddenException.class, () -> service.select(orderId, r.getId(), UUID.randomUUID()));
    }

    @Test
    void select_SplitViolatesCurrentLimits_Fails() {
        OrderResponse r = pending(2, snapshot(100, 700, 200));

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.select(orderId, r.getId(), customerId));

        assertEquals(ErrorCode.MILESTONE_SPLIT_UNBALANCED, ex.getErrorCode());
        assertEquals(OrderStatus.PUBLISHED, order.getStatus());
    }

    private OrderResponse pendingOf(UUID otherBrigadeId) {
        User other =
                User.builder().role(UserRole.BRIGADE).fullName("Другая бригада").build();
        other.setId(otherBrigadeId);
        OrderResponse r = OrderResponse.builder()
                .order(order)
                .brigade(other)
                .baseRevision(2)
                .build();
        r.setId(UUID.randomUUID());
        return r;
    }

    // ── closeActive / onMilestonesReplaced ───────────────────────────────

    @Test
    void closeActive_ClosesAllPendingAndNotifiesBrigades() {
        OrderResponse a = pendingOf(UUID.randomUUID());
        OrderResponse b = pendingOf(UUID.randomUUID());
        when(responseRepository.findByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING))
                .thenReturn(List.of(a, b));

        int closed = service.closeActive(
                order, OrderResponseStatus.CLOSED, "Заказчик отменил заказ", "Заказчик отменил заказ");

        assertEquals(2, closed);
        assertEquals(OrderResponseStatus.CLOSED, a.getStatus());
        assertEquals("Заказчик отменил заказ", b.getDecisionReason());
        verify(notificationService, org.mockito.Mockito.times(2))
                .send(any(UUID.class), eq(NotificationState.ORDER), eq("Заказ закрыт"), anyString(), eq("/responses"));
    }

    @Test
    void closeActive_Expired_DoesNotNotifyBrigades() {
        OrderResponse a = pendingOf(UUID.randomUUID());
        when(responseRepository.findByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING))
                .thenReturn(List.of(a));

        service.closeActive(order, OrderResponseStatus.EXPIRED, "Срок публикации заказа истёк", null);

        assertEquals(OrderResponseStatus.EXPIRED, a.getStatus());
        verify(notificationService, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void onMilestonesReplaced_NotifiesOnlyBrigadesWhoseResponseWasUpToDate() {
        order.setMilestonesRevision(3);
        OrderResponse fresh = pendingOf(UUID.randomUUID());
        fresh.setBaseRevision(2);
        OrderResponse alreadyStale = pendingOf(UUID.randomUUID());
        alreadyStale.setBaseRevision(1);
        when(responseRepository.findByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING))
                .thenReturn(List.of(fresh, alreadyStale));

        service.onMilestonesReplaced(order);

        verify(notificationService)
                .send(
                        eq(fresh.getBrigade().getId()),
                        eq(NotificationState.ORDER),
                        anyString(),
                        anyString(),
                        eq("/feed/" + orderId));
        verify(notificationService, org.mockito.Mockito.times(1)).send(any(), any(), any(), any(), any());
    }

    // ── list ─────────────────────────────────────────────────────────────

    @Test
    void list_Customer_SeesAllResponses() {
        OrderResponse r = pendingOf(UUID.randomUUID());
        when(responseRepository.findByOrderIdOrderByCreatedAtDesc(orderId)).thenReturn(List.of(r));
        when(assembler.toDtos(List.of(r))).thenReturn(List.of(dto));

        List<OrderResponseDto> result = service.list(orderId, customerId, "CUSTOMER");

        assertEquals(1, result.size());
        verify(responseRepository, never()).findByOrderIdAndBrigadeIdOrderByCreatedAtDesc(any(), any());
    }

    @Test
    void list_Brigade_SeesOnlyOwnResponses() {
        OrderResponse r = pendingOf(brigadeId);
        when(responseRepository.findByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, brigadeId))
                .thenReturn(List.of(r));
        when(assembler.toDtos(List.of(r))).thenReturn(List.of(dto));

        List<OrderResponseDto> result = service.list(orderId, brigadeId, "BRIGADE");

        assertEquals(1, result.size());
        verify(responseRepository, never()).findByOrderIdOrderByCreatedAtDesc(any());
    }

    @Test
    void list_AnotherCustomer_IsForbidden() {
        assertThrows(ForbiddenException.class, () -> service.list(orderId, UUID.randomUUID(), "CUSTOMER"));
    }

    @Test
    void list_AssemblerOrderIsKept_EmptyList() {
        when(responseRepository.findByOrderIdOrderByCreatedAtDesc(orderId)).thenReturn(List.of());
        when(assembler.toDtos(List.of())).thenReturn(List.of());

        assertTrue(service.list(orderId, customerId, "CUSTOMER").isEmpty());
    }
}
