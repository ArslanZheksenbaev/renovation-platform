package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.config.PaymentProperties;
import kz.stroycheck.dto.BrigadeRequisitesDto;
import kz.stroycheck.dto.OrderPaymentsDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.StagePaymentDto;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.kafka.event.PaymentEvent;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.DisputeRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.security.OrderAccessChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StagePaymentServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-24T10:00:00Z");

    @Mock
    private StagePaymentRepository paymentRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private BrigadeRepository brigadeRepository;

    @Mock
    private DisputeRepository disputeRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private OrderService orderService;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    @Mock
    private NotificationService notificationService;

    @Mock
    private StorageService storageService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private MilestoneEventService journal;

    private final MinioConfig minioConfig = new MinioConfig();
    private final PaymentProperties properties = new PaymentProperties();
    private final Clock clock = Clock.fixed(NOW, ZoneId.of("Asia/Almaty"));

    private StagePaymentService service;

    private UUID orderId;
    private UUID milestoneId;
    private User customer;
    private User brigade;
    private Order order;
    private Milestone milestone;
    private StagePayment payment;
    private BrigadeProfile brigadeProfile;

    @BeforeEach
    void setUp() {
        service = new StagePaymentService(
                paymentRepository,
                orderRepository,
                brigadeRepository,
                disputeRepository,
                userRepository,
                orderService,
                orderAccessChecker,
                notificationService,
                storageService,
                minioConfig,
                properties,
                eventPublisher,
                clock,
                journal);

        orderId = UUID.randomUUID();
        milestoneId = UUID.randomUUID();
        customer = User.builder().role(UserRole.CUSTOMER).fullName("Customer").build();
        customer.setId(UUID.randomUUID());
        brigade = User.builder().role(UserRole.BRIGADE).fullName("Brigade").build();
        brigade.setId(UUID.randomUUID());

        order = Order.builder()
                .customer(customer)
                .brigade(brigade)
                .title("House")
                .build();
        order.setId(orderId);
        milestone = Milestone.builder()
                .order(order)
                .title("Foundation")
                .amount(150_000L)
                .sortOrder(1)
                .status(MilestoneStatus.CONFIRMED)
                .build();
        milestone.setId(milestoneId);
        payment = StagePayment.builder()
                .milestone(milestone)
                .amount(new BigDecimal("150000.00"))
                .status(StagePaymentStatus.NOT_DUE)
                .build();
        payment.setId(UUID.randomUUID());

        brigadeProfile = BrigadeProfile.builder()
                .user(brigade)
                .kaspiPhone("+77001234567")
                .iban("KZ123456789012345678")
                .totalEarned(0L)
                .build();

        when(paymentRepository.findByMilestoneId(milestoneId)).thenReturn(Optional.of(payment));
        when(paymentRepository.findById(payment.getId())).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any(StagePayment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(paymentRepository.saveAndFlush(any(StagePayment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(brigadeRepository.findByUserId(brigade.getId())).thenReturn(Optional.of(brigadeProfile));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(userRepository.findById(brigade.getId())).thenReturn(Optional.of(brigade));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private PaymentEvent lastEvent() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, atLeastOnce()).publishEvent(captor.capture());
        return (PaymentEvent) captor.getAllValues().stream()
                .filter(PaymentEvent.class::isInstance)
                .reduce((a, b) -> b)
                .orElseThrow();
    }

    // ── create / DUE ────────────────────────────────────────────────────

    @Test
    void createForMilestones_CreatesNotDuePaymentsWithMilestoneAmount() {
        service.createForMilestones(List.of(milestone));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<StagePayment>> captor = ArgumentCaptor.forClass(List.class);
        verify(paymentRepository).saveAll(captor.capture());
        StagePayment created = captor.getValue().get(0);
        assertEquals(StagePaymentStatus.NOT_DUE, created.getStatus());
        assertEquals(0, new BigDecimal("150000").compareTo(created.getAmount()));
        assertSame(milestone, created.getMilestone());
    }

    @Test
    void onMilestoneConfirmed_MovesNotDueToDue_AndNotifiesCustomer() {
        service.onMilestoneConfirmed(milestone);

        assertEquals(StagePaymentStatus.DUE, payment.getStatus());
        assertEquals(now(), payment.getDueAt());
        verify(notificationService)
                .send(
                        eq(customer.getId()),
                        eq(NotificationState.PAYMENT),
                        anyString(),
                        contains("150 000"),
                        anyString());
        assertEquals(PaymentEvent.DUE, lastEvent().type());
    }

    @Test
    void onMilestoneConfirmed_CreatesPaymentIfMissing() {
        when(paymentRepository.findByMilestoneId(milestoneId)).thenReturn(Optional.empty());

        service.onMilestoneConfirmed(milestone);

        ArgumentCaptor<StagePayment> captor = ArgumentCaptor.forClass(StagePayment.class);
        verify(paymentRepository).save(captor.capture());
        assertEquals(StagePaymentStatus.DUE, captor.getValue().getStatus());
    }

    @Test
    void onMilestoneConfirmed_SkipsWhenAlreadyDue() {
        payment.setStatus(StagePaymentStatus.DUE);

        service.onMilestoneConfirmed(milestone);

        verify(paymentRepository, never()).save(any());
        verifyNoInteractions(notificationService);
    }

    // ── mark-paid ───────────────────────────────────────────────────────

    @Test
    void markPaid_WithoutReceipt_SetsAutoConfirmDeadline() {
        payment.setStatus(StagePaymentStatus.DUE);
        payment.setLastRemindedAt(now().minusDays(1));

        StagePaymentDto dto =
                service.markPaid(orderId, milestoneId, customer.getId(), PaymentMethod.KASPI_TRANSFER, null);

        assertEquals(StagePaymentStatus.MARKED_PAID, dto.status());
        assertEquals(PaymentMethod.KASPI_TRANSFER, payment.getMethod());
        assertEquals(now(), payment.getMarkedPaidAt());
        assertEquals(now().plusDays(7), payment.getAutoConfirmAt());
        assertNull(payment.getAutoConfirmWarnedAt());
        assertNull(payment.getLastRemindedAt());
        assertFalse(dto.hasReceipt());
        verifyNoInteractions(storageService);
        verify(notificationService)
                .send(eq(brigade.getId()), eq(NotificationState.PAYMENT), anyString(), anyString(), anyString());
        assertEquals(PaymentEvent.MARKED_PAID, lastEvent().type());
    }

    @Test
    void markPaid_WithReceipt_UploadsToDocumentsBucket() {
        payment.setStatus(StagePaymentStatus.DUE);
        MockMultipartFile receipt = new MockMultipartFile("receipt", "r.pdf", "application/pdf", new byte[] {1, 2});
        when(storageService.upload(eq("stroycheck-documents"), eq(receipt), anyString()))
                .thenReturn("receipts/x/y/z.pdf");

        StagePaymentDto dto =
                service.markPaid(orderId, milestoneId, customer.getId(), PaymentMethod.KASPI_TRANSFER, receipt);

        assertTrue(dto.hasReceipt());
        assertEquals("receipts/x/y/z.pdf", payment.getReceiptKey());
        verify(storageService).upload("stroycheck-documents", receipt, "receipts/" + orderId + "/" + milestoneId);
    }

    @Test
    void markPaid_InvalidReceiptType_Throws() {
        payment.setStatus(StagePaymentStatus.DUE);
        MockMultipartFile receipt =
                new MockMultipartFile("receipt", "r.exe", "application/x-msdownload", new byte[] {1});

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.markPaid(orderId, milestoneId, customer.getId(), PaymentMethod.BANK_TRANSFER, receipt));
        assertEquals(ErrorCode.PAYMENT_RECEIPT_INVALID, ex.getErrorCode());
    }

    @Test
    void markPaid_TooLargeReceipt_Throws() {
        payment.setStatus(StagePaymentStatus.DUE);
        MockMultipartFile receipt = new MockMultipartFile(
                "receipt", "r.png", "image/png", new byte[(int) StagePaymentService.MAX_RECEIPT_SIZE + 1]);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.markPaid(orderId, milestoneId, customer.getId(), PaymentMethod.KASPI_TRANSFER, receipt));
        assertEquals(ErrorCode.PAYMENT_RECEIPT_INVALID, ex.getErrorCode());
    }

    @Test
    void markPaid_ByBrigade_Forbidden() {
        payment.setStatus(StagePaymentStatus.DUE);

        assertThrows(
                ForbiddenException.class,
                () -> service.markPaid(orderId, milestoneId, brigade.getId(), PaymentMethod.KASPI_TRANSFER, null));
    }

    @Test
    void markPaid_WithoutMethod_Throws() {
        payment.setStatus(StagePaymentStatus.DUE);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> service.markPaid(orderId, milestoneId, customer.getId(), null, null));
        assertEquals(ErrorCode.GENERAL_VALIDATION_ERROR, ex.getErrorCode());
    }

    @Test
    void markPaid_Cash_Rejected() {
        payment.setStatus(StagePaymentStatus.DUE);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.markPaid(orderId, milestoneId, customer.getId(), PaymentMethod.CASH, null));
        assertEquals(ErrorCode.GENERAL_VALIDATION_ERROR, ex.getErrorCode());
        assertEquals(StagePaymentStatus.DUE, payment.getStatus());
        assertNull(payment.getMethod());
        verifyNoInteractions(storageService, notificationService);
    }

    @Test
    void markPaid_WhenNotDue_InvalidState() {
        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.markPaid(orderId, milestoneId, customer.getId(), PaymentMethod.KASPI_TRANSFER, null));
        assertEquals(ErrorCode.PAYMENT_INVALID_STATE, ex.getErrorCode());
    }

    @Test
    void markPaid_MilestoneOfAnotherOrder_Throws() {
        payment.setStatus(StagePaymentStatus.DUE);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.markPaid(
                        UUID.randomUUID(), milestoneId, customer.getId(), PaymentMethod.KASPI_TRANSFER, null));
        assertEquals(ErrorCode.GENERAL_VALIDATION_ERROR, ex.getErrorCode());
    }

    @Test
    void markPaid_UnknownMilestone_NotFound() {
        UUID other = UUID.randomUUID();
        when(paymentRepository.findByMilestoneId(other)).thenReturn(Optional.empty());

        assertThrows(
                ResourceNotFoundException.class,
                () -> service.markPaid(orderId, other, customer.getId(), PaymentMethod.KASPI_TRANSFER, null));
    }

    // ── confirm ─────────────────────────────────────────────────────────

    @Test
    void confirm_ByBrigade_ConfirmsAndAddsEarnings_AndChecksCompletion() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);
        payment.setAutoConfirmAt(now().plusDays(3));

        StagePaymentDto dto = service.confirm(orderId, milestoneId, brigade.getId());

        assertEquals(StagePaymentStatus.CONFIRMED, dto.status());
        assertEquals(PaymentConfirmedBy.BRIGADE, payment.getConfirmedBy());
        assertEquals(now(), payment.getConfirmedAt());
        assertNull(payment.getAutoConfirmAt());
        assertEquals(150_000L, brigadeProfile.getTotalEarned());
        verify(orderService).checkAndCompleteOrder(orderId);
        PaymentEvent event = lastEvent();
        assertEquals(PaymentEvent.CONFIRMED, event.type());
        assertFalse(event.auto());
    }

    @Test
    void confirm_FromDue_InvalidState() {
        payment.setStatus(StagePaymentStatus.DUE);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.confirm(orderId, milestoneId, brigade.getId()));
        assertEquals(ErrorCode.PAYMENT_INVALID_STATE, ex.getErrorCode());
        verify(orderService, never()).checkAndCompleteOrder(any());
    }

    @Test
    void confirm_ByCustomer_Forbidden() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);

        assertThrows(ForbiddenException.class, () -> service.confirm(orderId, milestoneId, customer.getId()));
    }

    // ── dispute ─────────────────────────────────────────────────────────

    @Test
    void dispute_ByBrigade_StopsAutoConfirm_AndCreatesPaymentDispute() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);
        payment.setAutoConfirmAt(now().plusDays(1));

        StagePaymentDto dto = service.dispute(orderId, milestoneId, brigade.getId(), "Деньги не пришли");

        assertEquals(StagePaymentStatus.DISPUTED, dto.status());
        assertNull(payment.getAutoConfirmAt());
        ArgumentCaptor<Dispute> captor = ArgumentCaptor.forClass(Dispute.class);
        verify(disputeRepository).save(captor.capture());
        assertEquals(DisputeType.PAYMENT, captor.getValue().getType());
        assertEquals("Деньги не пришли", captor.getValue().getDescription());
        assertSame(brigade, captor.getValue().getRaisedBy());
        assertEquals(PaymentEvent.DISPUTED, lastEvent().type());
    }

    @Test
    void dispute_WhenConfirmed_InvalidState() {
        payment.setStatus(StagePaymentStatus.CONFIRMED);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> service.dispute(orderId, milestoneId, brigade.getId(), "x"));
        assertEquals(ErrorCode.PAYMENT_INVALID_STATE, ex.getErrorCode());
    }

    @Test
    void dispute_ByCustomer_Forbidden() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);

        assertThrows(ForbiddenException.class, () -> service.dispute(orderId, milestoneId, customer.getId(), "x"));
    }

    // ── admin resolution ────────────────────────────────────────────────

    @Test
    void resolveDispute_Received_ConfirmsByAdmin() {
        payment.setStatus(StagePaymentStatus.DISPUTED);

        service.resolveDispute(milestoneId, true);

        assertEquals(StagePaymentStatus.CONFIRMED, payment.getStatus());
        assertEquals(PaymentConfirmedBy.ADMIN, payment.getConfirmedBy());
        verify(orderService).checkAndCompleteOrder(orderId);
    }

    @Test
    void resolveDispute_NotReceived_BackToDue_AndResetsCountdown() {
        payment.setStatus(StagePaymentStatus.DISPUTED);
        payment.setMethod(PaymentMethod.CASH);
        payment.setMarkedPaidAt(now().minusDays(2));
        payment.setAutoConfirmWarnedAt(now().minusDays(1));

        service.resolveDispute(milestoneId, false);

        assertEquals(StagePaymentStatus.DUE, payment.getStatus());
        assertNull(payment.getMethod());
        assertNull(payment.getMarkedPaidAt());
        assertNull(payment.getAutoConfirmWarnedAt());
        assertEquals(now(), payment.getDueAt());
        verify(orderService, never()).checkAndCompleteOrder(any());
        verify(journal).record(eq(milestoneId), any(), eq(MilestoneEventType.PAYMENT_DUE), any(Object[].class));
    }

    @Test
    void resolveDispute_WhenNotDisputed_InvalidState() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.resolveDispute(milestoneId, true));
        assertEquals(ErrorCode.PAYMENT_INVALID_STATE, ex.getErrorCode());
    }

    // ── auto-confirmation ───────────────────────────────────────────────

    @Test
    void warnAutoConfirm_SendsWarningOnce() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);
        payment.setAutoConfirmAt(now().plusHours(20));

        assertTrue(service.warnAutoConfirm(payment.getId()));
        assertEquals(now(), payment.getAutoConfirmWarnedAt());

        assertFalse(service.warnAutoConfirm(payment.getId()));
        verify(notificationService, times(1))
                .send(eq(brigade.getId()), eq(NotificationState.PAYMENT), anyString(), contains("24 ч"), anyString());
    }

    @Test
    void warnAutoConfirm_LateWarning_PostponesDeadlineToFullWindow() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);
        payment.setAutoConfirmAt(now().minusDays(2)); // scheduler was down

        service.warnAutoConfirm(payment.getId());

        assertEquals(now().plusDays(1), payment.getAutoConfirmAt());
    }

    @Test
    void warnAutoConfirm_SkipsWhenNotMarkedPaid() {
        payment.setStatus(StagePaymentStatus.DISPUTED);

        assertFalse(service.warnAutoConfirm(payment.getId()));
        verifyNoInteractions(notificationService);
    }

    @Test
    void autoConfirm_AfterWarningAndDeadline_ConfirmsAsAuto() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);
        payment.setAutoConfirmWarnedAt(now().minusDays(1));
        payment.setAutoConfirmAt(now().minusMinutes(1));

        assertTrue(service.autoConfirm(payment.getId()));

        assertEquals(StagePaymentStatus.CONFIRMED, payment.getStatus());
        assertEquals(PaymentConfirmedBy.AUTO, payment.getConfirmedBy());
        assertEquals(150_000L, brigadeProfile.getTotalEarned());
        assertTrue(lastEvent().auto());
        verify(orderService).checkAndCompleteOrder(orderId);
        verify(notificationService)
                .send(eq(brigade.getId()), eq(NotificationState.PAYMENT), anyString(), contains("7 дн"), anyString());
        verify(notificationService)
                .send(eq(customer.getId()), eq(NotificationState.PAYMENT), anyString(), anyString(), anyString());
    }

    @Test
    void autoConfirm_WithoutWarning_DoesNothing() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);
        payment.setAutoConfirmAt(now().minusDays(1));

        assertFalse(service.autoConfirm(payment.getId()));
        assertEquals(StagePaymentStatus.MARKED_PAID, payment.getStatus());
    }

    @Test
    void autoConfirm_BeforeDeadline_DoesNothing() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);
        payment.setAutoConfirmWarnedAt(now().minusHours(1));
        payment.setAutoConfirmAt(now().plusHours(23));

        assertFalse(service.autoConfirm(payment.getId()));
    }

    @Test
    void autoConfirm_AfterDispute_DoesNothing() {
        payment.setStatus(StagePaymentStatus.DISPUTED);
        payment.setAutoConfirmWarnedAt(now().minusDays(2));

        assertFalse(service.autoConfirm(payment.getId()));
        verify(orderService, never()).checkAndCompleteOrder(any());
    }

    @Test
    void autoConfirm_UnknownPayment_DoesNothing() {
        assertFalse(service.autoConfirm(UUID.randomUUID()));
    }

    // ── reminders ───────────────────────────────────────────────────────

    @Test
    void remind_Due_NotifiesCustomer() {
        payment.setStatus(StagePaymentStatus.DUE);

        assertTrue(service.remind(payment.getId()));

        assertEquals(now(), payment.getLastRemindedAt());
        verify(notificationService)
                .send(eq(customer.getId()), eq(NotificationState.PAYMENT), anyString(), anyString(), anyString());
    }

    @Test
    void remind_MarkedPaid_NotifiesBrigadeWithAutoConfirmDate() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);
        payment.setAutoConfirmAt(now().plusDays(4));

        assertTrue(service.remind(payment.getId()));

        verify(notificationService)
                .send(
                        eq(brigade.getId()),
                        eq(NotificationState.PAYMENT),
                        anyString(),
                        contains("автоматически"),
                        anyString());
    }

    @Test
    void remind_MarkedPaid_AutoConfirmDisabled_NoHint() {
        properties.getAutoConfirm().setEnabled(false);
        payment.setStatus(StagePaymentStatus.MARKED_PAID);
        payment.setAutoConfirmAt(now().plusDays(4));

        service.remind(payment.getId());

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(notificationService).send(eq(brigade.getId()), any(), anyString(), body.capture(), anyString());
        assertFalse(body.getValue().contains("автоматически"));
    }

    @Test
    void remind_Confirmed_DoesNothing() {
        payment.setStatus(StagePaymentStatus.CONFIRMED);

        assertFalse(service.remind(payment.getId()));
        verifyNoInteractions(notificationService);
    }

    // ── queries ─────────────────────────────────────────────────────────

    @Test
    void getOrderPayments_Customer_SeesRequisitesOnlyForDue() {
        payment.setStatus(StagePaymentStatus.DUE);
        Milestone second = Milestone.builder()
                .order(order)
                .title("Walls")
                .amount(50_000L)
                .sortOrder(2)
                .build();
        second.setId(UUID.randomUUID());
        StagePayment confirmed = StagePayment.builder()
                .milestone(second)
                .amount(new BigDecimal("50000"))
                .status(StagePaymentStatus.CONFIRMED)
                .build();
        when(paymentRepository.findByOrderId(orderId)).thenReturn(List.of(payment, confirmed));

        OrderPaymentsDto dto = service.getOrderPayments(orderId, customer.getId());

        assertEquals(2, dto.totalStages());
        assertEquals(2, dto.acceptedStages());
        assertEquals(0, new BigDecimal("50000").compareTo(dto.paidAmount()));
        assertEquals(0, new BigDecimal("200000").compareTo(dto.totalAmount()));
        assertEquals("+77001234567", dto.payments().get(0).brigadeRequisites().kaspiPhone());
        assertNull(dto.payments().get(1).brigadeRequisites());
    }

    @Test
    void getOrderPayments_Brigade_NeverSeesRequisitesBlock() {
        payment.setStatus(StagePaymentStatus.DUE);
        when(paymentRepository.findByOrderId(orderId)).thenReturn(List.of(payment));

        OrderPaymentsDto dto = service.getOrderPayments(orderId, brigade.getId());

        assertNull(dto.payments().get(0).brigadeRequisites());
        verify(orderAccessChecker).checkAccess(order, brigade.getId());
    }

    @Test
    void getOrderPayments_OrderNotFound() {
        UUID other = UUID.randomUUID();
        when(orderRepository.findById(other)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.getOrderPayments(other, customer.getId()));
    }

    @Test
    void getMyPayments_ReturnsPage() {
        payment.setStatus(StagePaymentStatus.DUE);
        when(paymentRepository.findForUser(eq(customer.getId()), any())).thenReturn(new PageImpl<>(List.of(payment)));

        PageResponse<StagePaymentDto> page = service.getMyPayments(customer.getId(), 0, 20);

        assertEquals(1, page.total());
        assertNull(page.items().get(0).brigadeRequisites());
    }

    @Test
    void getReceiptUrl_ReturnsShortLivedPresignedUrl() {
        payment.setReceiptKey("receipts/a.pdf");
        when(storageService.getPresignedUrl("stroycheck-documents", "receipts/a.pdf", 900))
                .thenReturn("http://minio/receipt");

        assertEquals("http://minio/receipt", service.getReceiptUrl(orderId, milestoneId, customer.getId()));
        verify(orderAccessChecker).checkAccess(order, customer.getId());
    }

    @Test
    void getReceiptUrl_NoReceipt_NotFound() {
        assertThrows(
                ResourceNotFoundException.class, () -> service.getReceiptUrl(orderId, milestoneId, customer.getId()));
    }

    @Test
    void getUnpaidBefore_DelegatesToRepository() {
        when(paymentRepository.sumUnpaidBefore(eq(orderId), eq(3), anyList())).thenReturn(new BigDecimal("1000"));

        assertEquals(new BigDecimal("1000"), service.getUnpaidBefore(orderId, 3));
    }

    // ── requisites ──────────────────────────────────────────────────────

    @Test
    void requisites_GetAndUpdate() {
        assertEquals(
                "KZ123456789012345678", service.getMyRequisites(brigade.getId()).iban());

        BrigadeRequisitesDto updated =
                service.updateMyRequisites(brigade.getId(), new BrigadeRequisitesDto(" +77009998877 ", ""));

        assertEquals("+77009998877", updated.kaspiPhone());
        assertNull(updated.iban());
        verify(brigadeRepository).save(brigadeProfile);
    }

    @Test
    void requisites_NoBrigadeProfile_NotFound() {
        assertThrows(ResourceNotFoundException.class, () -> service.getMyRequisites(customer.getId()));
    }

    // ── PARTIAL amount change ───────────────────────────────────────────

    @Test
    void changeAmount_LowersAmountAndJournals() {
        UUID adminId = UUID.randomUUID();

        service.changeAmount(milestoneId, new BigDecimal("100000"), adminId);

        assertEquals(new BigDecimal("100000"), payment.getAmount());
        verify(journal)
                .record(
                        eq(milestoneId),
                        eq(adminId),
                        eq(MilestoneEventType.PAYMENT_AMOUNT_CHANGED),
                        any(Object[].class));
    }

    @Test
    void changeAmount_NotLowerOrZero_Rejected() {
        assertThrows(BusinessException.class, () -> service.changeAmount(milestoneId, new BigDecimal("150000"), null));
        assertThrows(BusinessException.class, () -> service.changeAmount(milestoneId, BigDecimal.ZERO, null));
        assertThrows(BusinessException.class, () -> service.changeAmount(milestoneId, null, null));
        assertEquals(0, new BigDecimal("150000").compareTo(payment.getAmount()));
    }

    @Test
    void changeAmount_AfterMarkedPaid_InvalidState() {
        payment.setStatus(StagePaymentStatus.MARKED_PAID);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> service.changeAmount(milestoneId, new BigDecimal("1000"), null));
        assertEquals(ErrorCode.PAYMENT_INVALID_STATE, ex.getErrorCode());
    }

    @Test
    void transitions_AreJournaled() {
        service.onMilestoneConfirmed(milestone);
        verify(journal).record(eq(milestoneId), isNull(), eq(MilestoneEventType.PAYMENT_DUE), any(Object[].class));

        service.markPaid(orderId, milestoneId, customer.getId(), PaymentMethod.KASPI_TRANSFER, null);
        verify(journal)
                .record(
                        eq(milestoneId),
                        eq(customer.getId()),
                        eq(MilestoneEventType.PAYMENT_MARKED_PAID),
                        any(Object[].class));

        service.confirm(orderId, milestoneId, brigade.getId());
        verify(journal)
                .record(
                        eq(milestoneId),
                        eq(brigade.getId()),
                        eq(MilestoneEventType.PAYMENT_CONFIRMED),
                        any(Object[].class));
    }

    @Test
    void formatAmount_UsesSpaceSeparator() {
        assertEquals("1 250 000", StagePaymentService.formatAmount(new BigDecimal("1250000.00")));
    }

    @Test
    void defaultProperties_AreValid() {
        assertTrue(properties.isWarnBeforeValid());
        assertTrue(properties.isConfirmReminderValid());
        assertEquals(Duration.ofDays(7), properties.getAutoConfirm().getAfter());
    }
}
