package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.dto.*;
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
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

@ExtendWith(MockitoExtension.class)
class DisputeServiceTest {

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

    @org.mockito.Spy
    private java.time.Clock clock = java.time.Clock.systemUTC();

    @InjectMocks
    private DisputeService disputeService;

    private Dispute testDispute;
    private Order testOrder;
    private Milestone testMilestone;
    private User customer;
    private final UUID disputeId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        customer = User.builder().fullName("Customer").build();
        customer.setId(customerId);

        testOrder = Order.builder().customer(customer).build();
        testOrder.setId(orderId);

        testMilestone = Milestone.builder().build();
        testMilestone.setId(UUID.randomUUID());

        testDispute = Dispute.builder()
                .order(testOrder)
                .milestone(testMilestone)
                .raisedBy(customer)
                .status(DisputeStatus.OPEN)
                .messages(new ArrayList<>())
                .build();
        testDispute.setId(disputeId);
    }

    @Test
    void escalateToModerator_AfterNegotiationWindow_MovesToModeratingAndNotifies() {
        testDispute.setCreatedAt(java.time.OffsetDateTime.now(clock).minusHours(49));
        when(disputeRepository.findById(disputeId)).thenReturn(Optional.of(testDispute));

        assertTrue(disputeService.escalateToModerator(disputeId));

        assertEquals(DisputeStatus.MODERATING, testDispute.getStatus());
        verify(disputeRepository).save(testDispute);
        verify(notificationService)
                .send(eq(customerId), eq(NotificationState.DISPUTE), eq("Спор у модератора"), any(), any());
    }

    @Test
    void escalateToModerator_WithinNegotiationWindow_LeavesDisputeAlone() {
        testDispute.setCreatedAt(java.time.OffsetDateTime.now(clock).minusHours(47));
        when(disputeRepository.findById(disputeId)).thenReturn(Optional.of(testDispute));

        assertFalse(disputeService.escalateToModerator(disputeId));

        assertEquals(DisputeStatus.OPEN, testDispute.getStatus());
        verify(disputeRepository, never()).save(any());
    }

    @Test
    void escalateToModerator_AlreadyResolved_Skips() {
        testDispute.setStatus(DisputeStatus.RESOLVED);
        testDispute.setCreatedAt(java.time.OffsetDateTime.now(clock).minusDays(5));
        when(disputeRepository.findById(disputeId)).thenReturn(Optional.of(testDispute));

        assertFalse(disputeService.escalateToModerator(disputeId));
        verify(disputeRepository, never()).save(any());
    }

    @Test
    void getDispute_Success() {
        when(disputeRepository.findById(disputeId)).thenReturn(Optional.of(testDispute));
        doNothing().when(orderAccessChecker).checkAccess(testOrder, customerId);

        DisputeDto result = disputeService.getDispute(disputeId, customerId, "CUSTOMER");

        assertNotNull(result);
        assertEquals(disputeId, result.id());
    }

    @Test
    void listDisputes_Admin_Success() {
        Page<Dispute> page = new PageImpl<>(List.of(testDispute));
        when(disputeRepository.findAll(any(PageRequest.class))).thenReturn(page);

        PageResponse<DisputeDto> result = disputeService.listDisputes(UUID.randomUUID(), "ADMIN", 0, 10);

        assertEquals(1, result.items().size());
    }

    @Test
    void listDisputes_Brigade_Success() {
        UUID brigadeId = UUID.randomUUID();
        Page<Dispute> page = new PageImpl<>(List.of(testDispute));
        when(disputeRepository.findByOrderBrigadeId(eq(brigadeId), any(PageRequest.class)))
                .thenReturn(page);

        PageResponse<DisputeDto> result = disputeService.listDisputes(brigadeId, "BRIGADE", 0, 10);

        assertEquals(1, result.items().size());
    }

    @Test
    void sendMessage_Success() {
        SendMessageRequest req = new SendMessageRequest("Hello", List.of("url"));
        when(disputeRepository.findById(disputeId)).thenReturn(Optional.of(testDispute));
        doNothing().when(orderAccessChecker).checkAccess(testOrder, customerId);
        when(userRepository.findById(customerId)).thenReturn(Optional.of(customer));
        when(disputeMessageRepository.save(any())).thenAnswer(i -> {
            DisputeMessage m = i.getArgument(0);
            m.setId(UUID.randomUUID());
            return m;
        });

        DisputeMessageDto result = disputeService.sendMessage(disputeId, customerId, "CUSTOMER", req);

        assertNotNull(result);
        assertEquals("Hello", result.message());
        assertEquals(1, testDispute.getMessages().size());
    }

    @Test
    void sendMessage_AdminChangesStatus() {
        SendMessageRequest req = new SendMessageRequest("Hello", List.of("url"));
        UUID adminId = UUID.randomUUID();
        User admin = User.builder().fullName("Admin").build();
        admin.setId(adminId);

        when(disputeRepository.findById(disputeId)).thenReturn(Optional.of(testDispute));
        when(userRepository.findById(adminId)).thenReturn(Optional.of(admin));
        when(disputeMessageRepository.save(any())).thenAnswer(i -> {
            DisputeMessage m = i.getArgument(0);
            m.setId(UUID.randomUUID());
            return m;
        });

        disputeService.sendMessage(disputeId, adminId, "ADMIN", req);

        assertEquals(DisputeStatus.MODERATING, testDispute.getStatus());
        verify(disputeRepository).save(testDispute);
    }

    @Test
    void sendMessage_FailsIfClosed() {
        testDispute.setStatus(DisputeStatus.RESOLVED);
        when(disputeRepository.findById(disputeId)).thenReturn(Optional.of(testDispute));

        assertThrows(
                BusinessException.class,
                () -> disputeService.sendMessage(disputeId, customerId, "CUSTOMER", new SendMessageRequest("h", null)));
    }

    @Test
    void resolveDispute_MilestoneWithoutOutcome_Rejected() {
        ResolveDisputeRequest req = new ResolveDisputeRequest("Done", false);
        UUID adminId = UUID.randomUUID();

        when(disputeRepository.findById(disputeId)).thenReturn(Optional.of(testDispute));

        BusinessException ex =
                assertThrows(BusinessException.class, () -> disputeService.resolveDispute(disputeId, adminId, req));
        assertEquals(ErrorCode.DISPUTE_OUTCOME_INVALID, ex.getErrorCode());
        verify(milestoneService, never()).acceptAfterDispute(any(), any());
        verify(disputeRepository, never()).save(any());
    }

    @Test
    void resolveDispute_SuccessWithConfirm() {
        ResolveDisputeRequest req = new ResolveDisputeRequest("Done", true);
        UUID adminId = UUID.randomUUID();

        when(disputeRepository.findById(disputeId)).thenReturn(Optional.of(testDispute));
        when(disputeRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        DisputeDto result = disputeService.resolveDispute(disputeId, adminId, req);

        assertEquals(DisputeStatus.RESOLVED, result.status());
        assertEquals(kz.stroycheck.entity.DisputeOutcome.ACCEPTED, result.outcome());
        verify(milestoneService).acceptAfterDispute(testMilestone, adminId);
    }
}
