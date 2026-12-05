package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.dto.DisputeDto;
import kz.stroycheck.dto.ResolveDisputeRequest;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.repository.DisputeMessageRepository;
import kz.stroycheck.repository.DisputeRepository;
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

/** TZ-2, p. 3: dispute outcomes ACCEPTED / PARTIAL / REWORK_REQUIRED and payment decisions. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DisputeResolutionTest {

    private static final Instant NOW = Instant.parse("2026-11-24T10:00:00Z");

    @Mock
    private DisputeRepository disputeRepository;

    @Mock
    private DisputeMessageRepository disputeMessageRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private MilestoneService milestoneService;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    @Mock
    private StagePaymentService stagePaymentService;

    @Mock
    private MilestoneEventService eventService;

    @Mock
    private NotificationService notificationService;

    private final Clock clock = Clock.fixed(NOW, ZoneId.of("Asia/Almaty"));
    private DisputeService service;

    private final UUID adminId = UUID.randomUUID();
    private Dispute dispute;
    private Milestone milestone;
    private User customer;
    private User brigade;

    @BeforeEach
    void setUp() {
        service = new DisputeService(
                disputeRepository,
                disputeMessageRepository,
                userRepository,
                milestoneService,
                stagePaymentService,
                eventService,
                notificationService,
                clock,
                orderAccessChecker);

        customer = User.builder().fullName("C").build();
        customer.setId(UUID.randomUUID());
        brigade = User.builder().fullName("B").build();
        brigade.setId(UUID.randomUUID());
        Order order = Order.builder().customer(customer).brigade(brigade).build();
        order.setId(UUID.randomUUID());
        milestone = Milestone.builder()
                .order(order)
                .title("Плитка")
                .status(MilestoneStatus.DISPUTED)
                .build();
        milestone.setId(UUID.randomUUID());
        dispute = Dispute.builder()
                .order(order)
                .milestone(milestone)
                .raisedBy(customer)
                .type(DisputeType.MILESTONE)
                .description("x")
                .status(DisputeStatus.MODERATING)
                .build();
        dispute.setId(UUID.randomUUID());

        when(disputeRepository.findById(dispute.getId())).thenReturn(Optional.of(dispute));
        when(disputeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private ResolveDisputeRequest req(DisputeOutcome outcome, BigDecimal amount, OffsetDateTime dueAt) {
        return new ResolveDisputeRequest("Обоснование по фото", false, outcome, amount, dueAt);
    }

    @Test
    void accepted_ConfirmsMilestone_AndNotifiesBothWithJustification() {
        DisputeDto dto = service.resolveDispute(dispute.getId(), adminId, req(DisputeOutcome.ACCEPTED, null, null));

        assertEquals(DisputeOutcome.ACCEPTED, dto.outcome());
        assertEquals(DisputeStatus.RESOLVED, dto.status());
        verify(milestoneService).acceptAfterDispute(milestone, adminId);
        verify(notificationService)
                .send(
                        eq(customer.getId()),
                        eq(NotificationState.DISPUTE),
                        anyString(),
                        contains("Обоснование по фото"),
                        anyString());
        verify(notificationService)
                .send(
                        eq(brigade.getId()),
                        eq(NotificationState.DISPUTE),
                        anyString(),
                        contains("Обоснование по фото"),
                        anyString());
        verify(eventService)
                .record(
                        eq(milestone.getId()),
                        eq(adminId),
                        eq(MilestoneEventType.DISPUTE_RESOLVED),
                        any(Object[].class));
    }

    @Test
    void partial_LowersAmountBeforeConfirming() {
        BigDecimal amount = new BigDecimal("80000");

        DisputeDto dto = service.resolveDispute(dispute.getId(), adminId, req(DisputeOutcome.PARTIAL, amount, null));

        assertEquals(amount, dto.partialAmount());
        InOrder inOrder = inOrder(stagePaymentService, milestoneService);
        inOrder.verify(stagePaymentService).changeAmount(milestone.getId(), amount, adminId);
        inOrder.verify(milestoneService).acceptAfterDispute(milestone, adminId);
    }

    @Test
    void reworkRequired_NeedsFutureDeadline() {
        OffsetDateTime due = OffsetDateTime.now(clock).plusDays(7);

        DisputeDto dto =
                service.resolveDispute(dispute.getId(), adminId, req(DisputeOutcome.REWORK_REQUIRED, null, due));

        assertEquals(due, dto.reworkDueAt());
        verify(milestoneService).requireReworkAfterDispute(milestone, due, adminId);
    }

    @Test
    void reworkRequired_WithoutOrPastDeadline_Rejected() {
        assertThrows(
                BusinessException.class,
                () -> service.resolveDispute(
                        dispute.getId(), adminId, req(DisputeOutcome.REWORK_REQUIRED, null, null)));
        assertThrows(
                BusinessException.class,
                () -> service.resolveDispute(
                        dispute.getId(),
                        adminId,
                        req(
                                DisputeOutcome.REWORK_REQUIRED,
                                null,
                                OffsetDateTime.now(clock).minusHours(1))));
        verify(milestoneService, never()).requireReworkAfterDispute(any(), any(), any());
        assertEquals(DisputeStatus.MODERATING, dispute.getStatus());
    }

    @Test
    void paymentOutcomeOnMilestoneDispute_Rejected() {
        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.resolveDispute(
                        dispute.getId(), adminId, req(DisputeOutcome.PAYMENT_RECEIVED, null, null)));
        assertEquals(ErrorCode.DISPUTE_OUTCOME_INVALID, ex.getErrorCode());
    }

    @Test
    void blankJustification_Rejected() {
        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.resolveDispute(
                        dispute.getId(),
                        adminId,
                        new ResolveDisputeRequest("   ", false, DisputeOutcome.ACCEPTED, null, null)));
        assertEquals(ErrorCode.DISPUTE_OUTCOME_INVALID, ex.getErrorCode());
        verifyNoInteractions(milestoneService);
    }

    @Test
    void alreadyResolved_Rejected() {
        dispute.setStatus(DisputeStatus.RESOLVED);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.resolveDispute(dispute.getId(), adminId, req(DisputeOutcome.ACCEPTED, null, null)));
        assertEquals(ErrorCode.DISPUTE_ALREADY_RESOLVED, ex.getErrorCode());
    }

    @Test
    void paymentDispute_ReceivedAndNotReceived() {
        dispute.setType(DisputeType.PAYMENT);

        DisputeDto dto = service.resolveDispute(dispute.getId(), adminId, new ResolveDisputeRequest("Чек есть", true));
        assertEquals(DisputeOutcome.PAYMENT_RECEIVED, dto.outcome());
        verify(stagePaymentService).resolveDispute(milestone.getId(), true, adminId);

        dispute.setStatus(DisputeStatus.OPEN);
        dto = service.resolveDispute(dispute.getId(), adminId, new ResolveDisputeRequest("Чека нет", false));
        assertEquals(DisputeOutcome.PAYMENT_NOT_RECEIVED, dto.outcome());
        verify(stagePaymentService).resolveDispute(milestone.getId(), false, adminId);
        verify(milestoneService, never()).acceptAfterDispute(any(), any());
    }
}
