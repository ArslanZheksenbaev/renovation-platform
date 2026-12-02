package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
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
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.MilestoneSplitProperties;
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
import kz.stroycheck.entity.StagePayment;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.repository.MilestoneSplitProposalRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.OrderAccessChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MilestoneSplitServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-25T10:00:00Z");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private MilestoneSplitProposalRepository proposalRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private StagePaymentRepository stagePaymentRepository;

    @Mock
    private NotificationService notificationService;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    @Mock
    private OrderResponseService orderResponseService;

    private final Clock clock = Clock.fixed(NOW, ZoneId.of("Asia/Almaty"));

    private MilestoneSplitService service;

    private final UUID orderId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final UUID brigadeId = UUID.randomUUID();
    private User customer;
    private User brigade;
    private Order order;
    private Milestone m1;
    private Milestone m2;
    private Milestone m3;

    @BeforeEach
    void setUp() {
        service = new MilestoneSplitService(
                orderRepository,
                proposalRepository,
                userRepository,
                stagePaymentRepository,
                new MilestoneSplitPolicy(new MilestoneSplitProperties()),
                notificationService,
                orderAccessChecker,
                clock,
                orderResponseService);

        customer = User.builder().role(UserRole.CUSTOMER).fullName("Айгерим").build();
        customer.setId(customerId);
        brigade = User.builder().role(UserRole.BRIGADE).fullName("Мастер Строй").build();
        brigade.setId(brigadeId);

        order = Order.builder()
                .customer(customer)
                .brigade(brigade)
                .title("Ремонт")
                .status(OrderStatus.PENDING_BRIGADE)
                .totalAmount(1000L)
                .milestonesRevision(2)
                .milestones(new ArrayList<>())
                .build();
        order.setId(orderId);

        m1 = milestone("Демонтаж", 200L, 0, LocalDate.of(2026, 12, 10));
        m2 = milestone("Основные работы", 400L, 1, LocalDate.of(2027, 1, 20));
        m3 = milestone("Финиш", 400L, 2, LocalDate.of(2027, 2, 10));

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(userRepository.findById(brigadeId)).thenReturn(Optional.of(brigade));
        when(proposalRepository.save(any())).thenAnswer(i -> {
            MilestoneSplitProposal p = i.getArgument(0);
            if (p.getId() == null) {
                p.setId(UUID.randomUUID());
            }
            return p;
        });
        when(proposalRepository.findFirstByOrderIdAndStatus(orderId, SplitProposalStatus.PENDING))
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

    private CreateSplitProposalRequest request(int baseRevision, long a1, long a2, long a3) {
        return new CreateSplitProposalRequest(
                baseRevision,
                "Основные работы дороже",
                List.of(
                        new SplitProposalItemRequest(m1.getId(), a1, null),
                        new SplitProposalItemRequest(m2.getId(), a2, LocalDate.of(2027, 1, 30)),
                        new SplitProposalItemRequest(m3.getId(), a3, null)));
    }

    private MilestoneSplitProposal pendingProposal(int baseRevision, long a1, long a2, long a3) {
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        MilestoneSplitProposal p = MilestoneSplitProposal.builder()
                .order(order)
                .author(brigade)
                .baseRevision(baseRevision)
                .items(List.of(item(m1, a1, null), item(m2, a2, LocalDate.of(2027, 1, 30)), item(m3, a3, null)))
                .build();
        p.setId(UUID.randomUUID());
        when(proposalRepository.findByIdAndOrderId(p.getId(), orderId)).thenReturn(Optional.of(p));
        return p;
    }

    private static java.util.Map<String, String> item(Milestone m, long amount, LocalDate dueDate) {
        java.util.Map<String, String> s = new java.util.LinkedHashMap<>();
        s.put(MilestoneSplitProposal.KEY_MILESTONE_ID, m.getId().toString());
        s.put(MilestoneSplitProposal.KEY_TITLE, m.getTitle());
        s.put(MilestoneSplitProposal.KEY_OLD_AMOUNT, String.valueOf(m.getAmount()));
        s.put(MilestoneSplitProposal.KEY_AMOUNT, String.valueOf(amount));
        s.put(MilestoneSplitProposal.KEY_OLD_DUE_DATE, m.getDueDate().toString());
        s.put(MilestoneSplitProposal.KEY_DUE_DATE, (dueDate != null ? dueDate : m.getDueDate()).toString());
        return s;
    }

    // ── propose ──────────────────────────────────────────────────────────

    @Test
    void propose_SavesSnapshotAndNotifiesCustomer() {
        SplitProposalDto dto = service.propose(orderId, brigadeId, request(2, 150, 500, 350));

        assertEquals(SplitProposalStatus.PENDING, dto.status());
        assertEquals(2, dto.baseRevision());
        assertFalse(dto.stale());
        assertEquals(3, dto.items().size());
        SplitProposalDto.Item main = dto.items().get(1);
        assertEquals(m2.getId(), main.milestoneId());
        assertEquals(400L, main.oldAmount());
        assertEquals(500L, main.amount());
        assertEquals(LocalDate.of(2027, 1, 30), main.dueDate());
        // The due date is kept when not proposed
        assertEquals(m1.getDueDate(), dto.items().get(0).dueDate());
        // Milestones themselves are untouched until the customer accepts
        assertEquals(400L, m2.getAmount());
        verify(notificationService)
                .send(eq(customerId), eq(NotificationState.ORDER), anyString(), anyString(), eq("/orders/" + orderId));
    }

    @Test
    void propose_ReplacesPreviousPendingProposalBeforeInserting() {
        MilestoneSplitProposal old = MilestoneSplitProposal.builder()
                .order(order)
                .author(brigade)
                .baseRevision(2)
                .build();
        when(proposalRepository.findFirstByOrderIdAndStatus(orderId, SplitProposalStatus.PENDING))
                .thenReturn(Optional.of(old));

        service.propose(orderId, brigadeId, request(2, 150, 500, 350));

        assertEquals(SplitProposalStatus.WITHDRAWN, old.getStatus());
        InOrder flow = inOrder(proposalRepository);
        flow.verify(proposalRepository).saveAndFlush(old);
        flow.verify(proposalRepository).save(any(MilestoneSplitProposal.class));
    }

    @Test
    void propose_FailsForStaleRevision() {
        BusinessException ex = assertThrows(
                BusinessException.class, () -> service.propose(orderId, brigadeId, request(1, 150, 500, 350)));
        assertEquals(ErrorCode.ORDER_MILESTONES_CHANGED, ex.getErrorCode());
        verify(proposalRepository, never()).save(any());
    }

    @Test
    void propose_FailsForOtherBrigade() {
        assertThrows(
                ForbiddenException.class, () -> service.propose(orderId, UUID.randomUUID(), request(2, 150, 500, 350)));
    }

    @Test
    void propose_FailsWhenOrderIsNotWaitingForBrigade() {
        order.setStatus(OrderStatus.ACTIVE);
        BusinessException ex = assertThrows(
                BusinessException.class, () -> service.propose(orderId, brigadeId, request(2, 150, 500, 350)));
        assertEquals(ErrorCode.ORDER_INVALID_STATUS_TRANSITION, ex.getErrorCode());
    }

    @Test
    void propose_FailsWhenSumDiffersFromOrderAmount() {
        BusinessException ex = assertThrows(
                BusinessException.class, () -> service.propose(orderId, brigadeId, request(2, 150, 500, 400)));
        assertEquals(ErrorCode.ORDER_AMOUNT_MISMATCH, ex.getErrorCode());
    }

    @Test
    void propose_FailsWhenAMilestoneIsMissingOrDuplicated() {
        CreateSplitProposalRequest missing = new CreateSplitProposalRequest(
                2,
                null,
                List.of(
                        new SplitProposalItemRequest(m1.getId(), 500L, null),
                        new SplitProposalItemRequest(m2.getId(), 500L, null)));
        assertEquals(
                ErrorCode.SPLIT_PROPOSAL_INVALID,
                assertThrows(BusinessException.class, () -> service.propose(orderId, brigadeId, missing))
                        .getErrorCode());

        CreateSplitProposalRequest duplicated = new CreateSplitProposalRequest(
                2,
                null,
                List.of(
                        new SplitProposalItemRequest(m1.getId(), 300L, null),
                        new SplitProposalItemRequest(m1.getId(), 300L, null),
                        new SplitProposalItemRequest(m3.getId(), 400L, null)));
        assertEquals(
                ErrorCode.SPLIT_PROPOSAL_INVALID,
                assertThrows(BusinessException.class, () -> service.propose(orderId, brigadeId, duplicated))
                        .getErrorCode());
    }

    @Test
    void propose_FailsWhenNothingChanges() {
        CreateSplitProposalRequest same = new CreateSplitProposalRequest(
                2,
                null,
                List.of(
                        new SplitProposalItemRequest(m1.getId(), 200L, null),
                        new SplitProposalItemRequest(m2.getId(), 400L, m2.getDueDate()),
                        new SplitProposalItemRequest(m3.getId(), 400L, null)));
        BusinessException ex = assertThrows(BusinessException.class, () -> service.propose(orderId, brigadeId, same));
        assertEquals(ErrorCode.SPLIT_PROPOSAL_UNCHANGED, ex.getErrorCode());
    }

    @Test
    void propose_IsLimitedByTheSamePolicy() {
        // The brigade cannot push the customer into paying almost everything up front either
        BusinessException ex = assertThrows(
                BusinessException.class, () -> service.propose(orderId, brigadeId, request(2, 800, 100, 100)));
        assertEquals(ErrorCode.MILESTONE_SPLIT_UNBALANCED, ex.getErrorCode());
        verify(proposalRepository, never()).save(any());
    }

    // ── accept ───────────────────────────────────────────────────────────

    @Test
    void accept_AppliesAmountsAndActivatesOrder() {
        MilestoneSplitProposal p = pendingProposal(2, 150, 500, 350);
        StagePayment payment =
                StagePayment.builder().amount(BigDecimal.valueOf(400)).build();
        when(stagePaymentRepository.findByMilestoneId(m2.getId())).thenReturn(Optional.of(payment));

        SplitProposalDto dto = service.accept(orderId, p.getId(), customerId);

        assertEquals(SplitProposalStatus.ACCEPTED, dto.status());
        assertEquals(150L, m1.getAmount());
        assertEquals(500L, m2.getAmount());
        assertEquals(350L, m3.getAmount());
        assertEquals(0, new BigDecimal("50.00").compareTo(m2.getPercentOfTotal()));
        assertEquals(LocalDate.of(2027, 1, 30), m2.getDueDate());
        assertEquals(LocalDate.of(2026, 12, 10), m1.getDueDate());
        assertEquals(0, BigDecimal.valueOf(500).compareTo(payment.getAmount()));
        assertEquals(OrderStatus.ACTIVE, order.getStatus());
        assertEquals(OffsetDateTime.now(clock), order.getStartedAt());
        assertEquals(3, order.getMilestonesRevision());
        assertNotNull(p.getDecidedAt());
        verify(notificationService)
                .send(eq(brigadeId), eq(NotificationState.ORDER), anyString(), anyString(), anyString());
    }

    @Test
    void accept_FailsWhenMilestonesChangedAfterProposal() {
        MilestoneSplitProposal p = pendingProposal(1, 150, 500, 350);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.accept(orderId, p.getId(), customerId));

        assertEquals(ErrorCode.ORDER_MILESTONES_CHANGED, ex.getErrorCode());
        assertEquals(400L, m2.getAmount());
        assertEquals(OrderStatus.PENDING_BRIGADE, order.getStatus());
    }

    @Test
    void accept_FailsForDecidedProposal() {
        MilestoneSplitProposal p = pendingProposal(2, 150, 500, 350);
        p.setStatus(SplitProposalStatus.REJECTED);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.accept(orderId, p.getId(), customerId));
        assertEquals(ErrorCode.SPLIT_PROPOSAL_NOT_PENDING, ex.getErrorCode());
    }

    @Test
    void accept_OnlyByOrderOwner() {
        MilestoneSplitProposal p = pendingProposal(2, 150, 500, 350);
        assertThrows(ForbiddenException.class, () -> service.accept(orderId, p.getId(), brigadeId));
    }

    // ── reject / list / lifecycle ───────────────────────────────────────

    @Test
    void reject_KeepsCustomerSplitAndNotifiesBrigade() {
        MilestoneSplitProposal p = pendingProposal(2, 150, 500, 350);

        SplitProposalDto dto =
                service.reject(orderId, p.getId(), customerId, new RejectSplitProposalRequest("  Дорого  "));

        assertEquals(SplitProposalStatus.REJECTED, dto.status());
        assertEquals("Дорого", dto.decisionReason());
        assertEquals(400L, m2.getAmount());
        assertEquals(OrderStatus.PENDING_BRIGADE, order.getStatus());
        verify(notificationService)
                .send(eq(brigadeId), eq(NotificationState.ORDER), anyString(), anyString(), anyString());
    }

    @Test
    void reject_WithoutBodyHasNoReason() {
        MilestoneSplitProposal p = pendingProposal(2, 150, 500, 350);
        assertNull(service.reject(orderId, p.getId(), customerId, null).decisionReason());
    }

    @Test
    void list_MarksPendingProposalForOldRevisionAsStale() {
        MilestoneSplitProposal p = pendingProposal(1, 150, 500, 350);
        when(proposalRepository.findByOrderIdOrderByCreatedAtDesc(orderId)).thenReturn(List.of(p));

        List<SplitProposalDto> list = service.list(orderId, customerId);

        assertEquals(1, list.size());
        assertTrue(list.get(0).stale());
        verify(orderAccessChecker).checkAccess(order, customerId);
    }

    @Test
    void list_ChecksAccess() {
        doThrow(new ForbiddenException()).when(orderAccessChecker).checkAccess(eq(order), any());
        assertThrows(ForbiddenException.class, () -> service.list(orderId, UUID.randomUUID()));
    }

    @Test
    void onMilestonesReplaced_BumpsRevisionSupersedesProposalAndWarnsBrigade() {
        MilestoneSplitProposal p = pendingProposal(2, 150, 500, 350);
        when(proposalRepository.findFirstByOrderIdAndStatus(orderId, SplitProposalStatus.PENDING))
                .thenReturn(Optional.of(p));

        service.onMilestonesReplaced(order);

        assertEquals(3, order.getMilestonesRevision());
        assertEquals(SplitProposalStatus.SUPERSEDED, p.getStatus());
        verify(notificationService)
                .send(eq(brigadeId), eq(NotificationState.ORDER), anyString(), anyString(), anyString());
    }

    @Test
    void onMilestonesReplaced_PublishedOrderTellsResponseService() {
        order.setStatus(OrderStatus.PUBLISHED);
        order.setBrigade(null);

        service.onMilestonesReplaced(order);

        assertEquals(3, order.getMilestonesRevision());
        verify(orderResponseService).onMilestonesReplaced(order);
        verify(notificationService, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void onMilestonesReplaced_InDraftDoesNotNotify() {
        order.setStatus(OrderStatus.DRAFT);
        order.setBrigade(null);

        service.onMilestonesReplaced(order);

        assertEquals(3, order.getMilestonesRevision());
        verify(notificationService, never()).send(any(), any(), any(), any(), any());
    }
}
