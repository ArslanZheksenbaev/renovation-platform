package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.CreateMilestoneRequest;
import kz.stroycheck.dto.CriterionRequest;
import kz.stroycheck.dto.CriterionReview;
import kz.stroycheck.dto.DisputeMilestoneRequest;
import kz.stroycheck.dto.ReviewMilestoneRequest;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.mapper.MilestoneMapper;
import kz.stroycheck.repository.DisputeRepository;
import kz.stroycheck.repository.MilestoneEventRepository;
import kz.stroycheck.repository.MilestoneMediaRepository;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.repository.OrderRepository;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MilestoneServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-24T10:00:00Z");

    @Mock
    private MilestoneRepository milestoneRepository;

    @Mock
    private MilestoneMediaRepository milestoneMediaRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private StorageService storageService;

    @Mock
    private OrderService orderService;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    @Mock
    private MilestoneMapper milestoneMapper;

    @Mock
    private NotificationService notificationService;

    @Mock
    private StagePaymentService stagePaymentService;

    @Mock
    private CriteriaService criteriaService;

    @Mock
    private MilestoneEventService eventService;

    @Mock
    private MilestoneEventRepository eventRepository;

    @Mock
    private DisputeRepository disputeRepository;

    private final MinioConfig minioConfig = new MinioConfig();
    private final Clock clock = Clock.fixed(NOW, ZoneId.of("Asia/Almaty"));

    private MilestoneService milestoneService;

    private Order testOrder;
    private User customer;
    private User brigade;
    private Milestone testMilestone;
    private final UUID orderId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final UUID brigadeId = UUID.randomUUID();
    private final UUID milestoneId = UUID.randomUUID();

    @Mock
    private ContractGate contractGate;

    @Mock
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    @Mock
    private MilestoneSplitService splitService;

    private final kz.stroycheck.config.MilestoneSplitProperties splitProperties =
            new kz.stroycheck.config.MilestoneSplitProperties();

    @BeforeEach
    void setUp() {
        milestoneService = new MilestoneService(
                milestoneRepository,
                milestoneMediaRepository,
                orderRepository,
                userRepository,
                storageService,
                minioConfig,
                orderService,
                orderAccessChecker,
                milestoneMapper,
                notificationService,
                stagePaymentService,
                criteriaService,
                eventService,
                eventRepository,
                disputeRepository,
                contractGate,
                eventPublisher,
                clock,
                new MilestoneSplitPolicy(splitProperties),
                splitService);

        customer = User.builder().role(UserRole.CUSTOMER).build();
        customer.setId(customerId);
        brigade = User.builder().role(UserRole.BRIGADE).build();
        brigade.setId(brigadeId);

        testOrder = Order.builder()
                .customer(customer)
                .brigade(brigade)
                .status(OrderStatus.DRAFT)
                .totalAmount(1000L)
                .title("House")
                .milestones(new ArrayList<>())
                .build();
        testOrder.setId(orderId);

        testMilestone = Milestone.builder()
                .order(testOrder)
                .status(MilestoneStatus.PENDING)
                .title("M1")
                .amount(1000L)
                .sortOrder(1)
                .media(new ArrayList<>())
                .criteria(new ArrayList<>())
                .build();
        testMilestone.setId(milestoneId);

        when(milestoneRepository.findById(milestoneId)).thenReturn(Optional.of(testMilestone));
        when(milestoneRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(milestoneRepository.findByOrderIdOrderBySortOrderAsc(orderId)).thenReturn(List.of(testMilestone));
        when(userRepository.findById(customerId)).thenReturn(Optional.of(customer));
        when(userRepository.findById(brigadeId)).thenReturn(Optional.of(brigade));
        when(disputeRepository.save(any())).thenAnswer(i -> {
            Dispute d = i.getArgument(0);
            d.setId(UUID.randomUUID());
            return d;
        });
        when(milestoneMediaRepository.save(any())).thenAnswer(i -> {
            MilestoneMedia mm = i.getArgument(0);
            mm.setId(UUID.randomUUID());
            return mm;
        });
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private MilestoneCriterion criterion(String text, boolean photo) {
        MilestoneCriterion c = MilestoneCriterion.builder()
                .milestone(testMilestone)
                .text(text)
                .photoRequired(photo)
                .sortOrder(testMilestone.getCriteria().size())
                .build();
        c.setId(UUID.randomUUID());
        testMilestone.getCriteria().add(c);
        return c;
    }

    private void addBrigadePhoto(MilestoneCriterion c) {
        testMilestone
                .getMedia()
                .add(MilestoneMedia.builder().uploadedBy(brigade).criterion(c).build());
    }

    private ReviewMilestoneRequest review(CriterionReview... reviews) {
        return new ReviewMilestoneRequest(List.of(reviews));
    }

    // ── create ──────────────────────────────────────────────────────────

    @Test
    void createMilestones_Success_CreatesPaymentsAndCriteria() {
        List<CriterionRequest> criteria = List.of(new CriterionRequest("Ровно", true));
        List<CreateMilestoneRequest> reqs = List.of(new CreateMilestoneRequest(
                "M1", "D1", 1000L, java.math.BigDecimal.valueOf(100), 1, LocalDate.now(), criteria));

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(milestoneRepository.saveAll(anyList())).thenAnswer(i -> i.getArgument(0));

        milestoneService.createMilestones(orderId, customerId, reqs);

        // First save of a new order: nothing to delete, no extra flush
        verify(milestoneRepository, never()).flush();
        verify(milestoneRepository).saveAll(anyList());
        verify(stagePaymentService).createForMilestones(anyList());
        verify(criteriaService).createInitial(any(Milestone.class), eq(criteria));
        verify(splitService).onMilestonesReplaced(testOrder);
    }

    @Test
    void createMilestones_AllowedForPublishedOrder() {
        testOrder.setStatus(OrderStatus.PUBLISHED);
        List<CreateMilestoneRequest> reqs = List.of(new CreateMilestoneRequest(
                "M1", null, 1000L, null, 1, null, List.of(new CriterionRequest("Ровно", false))));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(milestoneRepository.saveAll(anyList())).thenAnswer(i -> i.getArgument(0));

        milestoneService.createMilestones(orderId, customerId, reqs);

        verify(splitService).onMilestonesReplaced(testOrder);
    }

    @Test
    void createMilestones_PublishedOrderRequiresCriteriaForEveryMilestone() {
        testOrder.setStatus(OrderStatus.PUBLISHED);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        List<CreateMilestoneRequest> reqs = List.of(
                new CreateMilestoneRequest(
                        "M1", null, 600L, null, 1, null, List.of(new CriterionRequest("Ровно", false))),
                new CreateMilestoneRequest("M2", null, 400L, null, 2, null, List.of()));

        BusinessException ex = assertThrows(
                BusinessException.class, () -> milestoneService.createMilestones(orderId, customerId, reqs));

        assertEquals(ErrorCode.ORDER_NOT_PUBLISHABLE, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("M2"));
        verify(milestoneRepository, never()).saveAll(anyList());
    }

    @Test
    void createMilestones_DraftOrderMayStillHaveNoCriteria() {
        List<CreateMilestoneRequest> reqs = List.of(new CreateMilestoneRequest("M1", null, 1000L, null, 1, null, null));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(milestoneRepository.saveAll(anyList())).thenAnswer(i -> i.getArgument(0));

        milestoneService.createMilestones(orderId, customerId, reqs);

        verify(milestoneRepository).saveAll(anyList());
    }

    @Test
    void createMilestones_FailsForActiveOrder() {
        testOrder.setStatus(OrderStatus.ACTIVE);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        List<CreateMilestoneRequest> reqs = List.of(new CreateMilestoneRequest(
                "M1", null, 1000L, null, 1, null, List.of(new CriterionRequest("Ровно", false))));

        assertThrows(BusinessException.class, () -> milestoneService.createMilestones(orderId, customerId, reqs));
        verify(milestoneRepository, never()).saveAll(anyList());
    }

    @Test
    void createMilestones_ReplacesExistingViaOrphanRemoval_WithoutBatchDelete() {
        testOrder.getMilestones().add(testMilestone);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(milestoneRepository.saveAll(anyList())).thenAnswer(i -> i.getArgument(0));
        List<CreateMilestoneRequest> reqs = List.of(new CreateMilestoneRequest(
                "M1", null, 1000L, null, 1, null, List.of(new CriterionRequest("Ровно", false))));

        milestoneService.createMilestones(orderId, customerId, reqs);

        // A batch delete next to orphanRemoval deleted the rows twice -> optimistic-lock 409 (MilestoneSplitIT)
        verify(milestoneRepository, never()).deleteAllInBatch(anyList());
        verify(milestoneMediaRepository, never()).deleteAllInBatch(anyList());
        verify(milestoneRepository).flush();
        assertFalse(testOrder.getMilestones().contains(testMilestone));
    }

    @Test
    void createMilestones_FailsOnUnbalancedSplit() {
        // 90% deferred to the last milestone: the main work would be paid with pennies
        List<CreateMilestoneRequest> reqs = List.of(
                new CreateMilestoneRequest("Демонтаж", null, 50L, null, 0, null),
                new CreateMilestoneRequest("Основные работы", null, 50L, null, 1, null),
                new CreateMilestoneRequest("Финиш", null, 900L, null, 2, null));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));

        BusinessException ex = assertThrows(
                BusinessException.class, () -> milestoneService.createMilestones(orderId, customerId, reqs));

        assertEquals(ErrorCode.MILESTONE_SPLIT_UNBALANCED, ex.getErrorCode());
        verify(milestoneRepository, never()).saveAll(anyList());
        verify(splitService, never()).onMilestonesReplaced(any());
    }

    @Test
    void createMilestones_ChecksLastMilestoneBySortOrderNotByRequestOrder() {
        // The 45% milestone comes last in the request but is the first one by sortOrder, so the 40% limit
        // for the last milestone does not apply to it
        List<CreateMilestoneRequest> reqs = List.of(
                new CreateMilestoneRequest("Финиш", null, 250L, null, 2, null),
                new CreateMilestoneRequest("Середина", null, 300L, null, 1, null),
                new CreateMilestoneRequest("Начало", null, 450L, null, 0, null));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(milestoneRepository.saveAll(anyList())).thenAnswer(i -> i.getArgument(0));

        milestoneService.createMilestones(orderId, customerId, reqs);

        verify(milestoneRepository).saveAll(anyList());
    }

    @Test
    void createMilestones_FailsOnAmountMismatch() {
        List<CreateMilestoneRequest> reqs = List.of(
                new CreateMilestoneRequest("M1", "D1", 500L, java.math.BigDecimal.valueOf(100), 1, LocalDate.now()));

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));

        assertThrows(BusinessException.class, () -> milestoneService.createMilestones(orderId, customerId, reqs));
    }

    @Test
    void createMilestones_FailsWhenJournalHasRecords() {
        testOrder.getMilestones().add(testMilestone);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(eventRepository.existsForOrder(orderId)).thenReturn(true);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> milestoneService.createMilestones(
                        orderId, customerId, List.of(new CreateMilestoneRequest("M1", null, 1000L, null, 1, null))));
        assertEquals(ErrorCode.MILESTONE_HAS_EVENTS, ex.getErrorCode());
        verify(milestoneRepository, never()).flush();
    }

    // ── submit ──────────────────────────────────────────────────────────

    @Test
    void submitMilestone_Success() {
        milestoneService.submitMilestone(orderId, milestoneId, brigadeId);

        assertEquals(MilestoneStatus.SUBMITTED, testMilestone.getStatus());
        assertEquals(now().plusHours(48), testMilestone.getAutoConfirmAt());
        verify(orderService).transitionToInProgress(orderId);
        verify(eventService)
                .record(eq(milestoneId), eq(brigadeId), eq(MilestoneEventType.SUBMITTED), any(Object[].class));
    }

    @Test
    void submitMilestone_FailsIfPreviousNotConfirmed() {
        Milestone m2 = Milestone.builder()
                .order(testOrder)
                .status(MilestoneStatus.PENDING)
                .title("M2")
                .sortOrder(2)
                .build();
        m2.setId(UUID.randomUUID());

        when(milestoneRepository.findById(m2.getId())).thenReturn(Optional.of(m2));
        // M1 is still pending
        when(milestoneRepository.findByOrderIdOrderBySortOrderAsc(orderId)).thenReturn(List.of(testMilestone, m2));

        assertThrows(BusinessException.class, () -> milestoneService.submitMilestone(orderId, m2.getId(), brigadeId));
    }

    @Test
    void submitMilestone_PhotoRequiredCriterionWithoutPhoto_Fails() {
        criterion("Швы ровные", true);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> milestoneService.submitMilestone(orderId, milestoneId, brigadeId));
        assertEquals(ErrorCode.CRITERIA_PHOTO_REQUIRED, ex.getErrorCode());
        assertEquals(MilestoneStatus.PENDING, testMilestone.getStatus());
    }

    @Test
    void submitMilestone_PhotoOfCustomerDoesNotCount() {
        MilestoneCriterion c = criterion("Швы ровные", true);
        testMilestone
                .getMedia()
                .add(MilestoneMedia.builder().uploadedBy(customer).criterion(c).build());

        assertThrows(BusinessException.class, () -> milestoneService.submitMilestone(orderId, milestoneId, brigadeId));
    }

    @Test
    void submitMilestone_AfterRework_ResetsNotMetOnly_AndRestartsTimer() {
        MilestoneCriterion met = criterion("A", false);
        met.setResult(CriterionResult.MET);
        MilestoneCriterion notMet = criterion("B", true);
        notMet.setResult(CriterionResult.NOT_MET);
        addBrigadePhoto(notMet);
        testMilestone.setStatus(MilestoneStatus.REWORK);
        testMilestone.setReworkCount(1);
        testMilestone.setReworkDueAt(now().minusDays(1));

        milestoneService.submitMilestone(orderId, milestoneId, brigadeId);

        assertEquals(MilestoneStatus.SUBMITTED, testMilestone.getStatus());
        assertEquals(CriterionResult.MET, met.getResult());
        assertEquals(CriterionResult.PENDING, notMet.getResult());
        assertNull(testMilestone.getReworkDueAt());
        assertEquals(now().plusHours(48), testMilestone.getAutoConfirmAt());
    }

    @Test
    void submitMilestone_ByCustomer_Forbidden() {
        assertThrows(
                ForbiddenException.class, () -> milestoneService.submitMilestone(orderId, milestoneId, customerId));
    }

    // ── review ──────────────────────────────────────────────────────────

    @Test
    void review_AllMet_Confirms() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        MilestoneCriterion a = criterion("A", false);
        MilestoneCriterion b = criterion("B", false);

        milestoneService.reviewMilestone(
                orderId,
                milestoneId,
                customerId,
                review(
                        new CriterionReview(a.getId(), CriterionResult.MET, null),
                        new CriterionReview(b.getId(), CriterionResult.MET, "ok")));

        assertEquals(MilestoneStatus.CONFIRMED, testMilestone.getStatus());
        assertEquals(CriterionResult.MET, a.getResult());
        assertEquals("ok", b.getComment());
        verify(stagePaymentService).onMilestoneConfirmed(testMilestone);
        verify(orderService).checkAndCompleteOrder(orderId);
        verify(eventService).record(eq(milestoneId), eq(customerId), eq(MilestoneEventType.CONFIRMED));
    }

    @Test
    void review_NotMet_FirstRefusal_GoesToRework() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        testMilestone.setAutoConfirmAt(now().plusHours(10));
        MilestoneCriterion a = criterion("A", false);
        MilestoneCriterion b = criterion("B", false);

        milestoneService.reviewMilestone(
                orderId,
                milestoneId,
                customerId,
                review(
                        new CriterionReview(a.getId(), CriterionResult.MET, null),
                        new CriterionReview(b.getId(), CriterionResult.NOT_MET, "Трещина")));

        assertEquals(MilestoneStatus.REWORK, testMilestone.getStatus());
        assertEquals(1, testMilestone.getReworkCount());
        assertNull(testMilestone.getAutoConfirmAt());
        assertEquals(CriterionResult.NOT_MET, b.getResult());
        assertEquals("Трещина", b.getComment());
        verify(stagePaymentService, never()).onMilestoneConfirmed(any());
        verify(disputeRepository, never()).save(any());
        verify(eventService)
                .record(eq(milestoneId), eq(customerId), eq(MilestoneEventType.REWORK_REQUESTED), any(Object[].class));
    }

    @Test
    void review_ThirdRefusal_OpensDisputeInsteadOfRework() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        testMilestone.setReworkCount(2);
        MilestoneCriterion b = criterion("B", false);

        milestoneService.reviewMilestone(
                orderId,
                milestoneId,
                customerId,
                review(new CriterionReview(b.getId(), CriterionResult.NOT_MET, "Опять")));

        assertEquals(MilestoneStatus.DISPUTED, testMilestone.getStatus());
        assertEquals(3, testMilestone.getReworkCount());
        assertEquals(OrderStatus.DISPUTED, testOrder.getStatus());
        ArgumentCaptor<Dispute> captor = ArgumentCaptor.forClass(Dispute.class);
        verify(disputeRepository).save(captor.capture());
        assertEquals(DisputeType.MILESTONE, captor.getValue().getType());
        assertTrue(captor.getValue().getCriteria().contains(b));
        assertSame(customer, captor.getValue().getRaisedBy());
    }

    @Test
    void review_AfterReworkRequiredDecision_NextRefusalOpensDispute() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        testMilestone.setReworkCount(3); // counter is not reset after REWORK_REQUIRED
        MilestoneCriterion b = criterion("B", false);

        milestoneService.reviewMilestone(
                orderId, milestoneId, customerId, review(new CriterionReview(b.getId(), CriterionResult.NOT_MET, "x")));

        assertEquals(MilestoneStatus.DISPUTED, testMilestone.getStatus());
    }

    @Test
    void review_NotMetWithoutComment_Rejected() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        MilestoneCriterion b = criterion("B", false);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> milestoneService.reviewMilestone(
                        orderId,
                        milestoneId,
                        customerId,
                        review(new CriterionReview(b.getId(), CriterionResult.NOT_MET, " "))));
        assertEquals(ErrorCode.MILESTONE_REVIEW_INVALID, ex.getErrorCode());
    }

    @Test
    void review_MissingCriterion_Rejected() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        MilestoneCriterion a = criterion("A", false);
        criterion("B", false);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> milestoneService.reviewMilestone(
                        orderId,
                        milestoneId,
                        customerId,
                        review(new CriterionReview(a.getId(), CriterionResult.MET, null))));
        assertEquals(ErrorCode.MILESTONE_REVIEW_INVALID, ex.getErrorCode());
    }

    @Test
    void review_AlreadyMetCriterion_Rejected() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        MilestoneCriterion met = criterion("A", false);
        met.setResult(CriterionResult.MET);
        MilestoneCriterion b = criterion("B", false);

        assertThrows(
                BusinessException.class,
                () -> milestoneService.reviewMilestone(
                        orderId,
                        milestoneId,
                        customerId,
                        review(
                                new CriterionReview(met.getId(), CriterionResult.NOT_MET, "x"),
                                new CriterionReview(b.getId(), CriterionResult.MET, null))));
    }

    @Test
    void review_PendingResult_Rejected() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        MilestoneCriterion a = criterion("A", false);

        assertThrows(
                BusinessException.class,
                () -> milestoneService.reviewMilestone(
                        orderId,
                        milestoneId,
                        customerId,
                        review(new CriterionReview(a.getId(), CriterionResult.PENDING, null))));
    }

    @Test
    void review_NotSubmitted_Rejected() {
        MilestoneCriterion a = criterion("A", false);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> milestoneService.reviewMilestone(
                        orderId,
                        milestoneId,
                        customerId,
                        review(new CriterionReview(a.getId(), CriterionResult.MET, null))));
        assertEquals(ErrorCode.MILESTONE_INVALID_STATUS, ex.getErrorCode());
    }

    @Test
    void review_ByBrigade_Forbidden() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);

        assertThrows(
                ForbiddenException.class,
                () -> milestoneService.reviewMilestone(orderId, milestoneId, brigadeId, review()));
    }

    // ── confirm / auto-confirm ──────────────────────────────────────────

    @Test
    void confirmMilestone_Success_MarksPendingCriteriaMet() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        MilestoneCriterion a = criterion("A", false);

        milestoneService.confirmMilestone(orderId, milestoneId, customerId);

        assertEquals(MilestoneStatus.CONFIRMED, testMilestone.getStatus());
        assertEquals(CriterionResult.MET, a.getResult());
        verify(orderService).checkAndCompleteOrder(orderId);
        verify(stagePaymentService).onMilestoneConfirmed(testMilestone);
        verify(eventPublisher).publishEvent(new kz.stroycheck.kafka.event.MilestoneActEvent(milestoneId));
    }

    @Test
    void autoConfirm_AfterDeadline_ConfirmsAsSystem() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        testMilestone.setAutoConfirmAt(now().minusMinutes(1));
        MilestoneCriterion a = criterion("A", false);

        assertTrue(milestoneService.autoConfirmMilestone(milestoneId));

        assertEquals(MilestoneStatus.CONFIRMED, testMilestone.getStatus());
        assertEquals(CriterionResult.MET, a.getResult());
        assertTrue(a.getComment().contains("Автоприёмка"));
        verify(eventService).record(eq(milestoneId), isNull(), eq(MilestoneEventType.AUTO_CONFIRMED));
        verify(eventPublisher).publishEvent(new kz.stroycheck.kafka.event.MilestoneActEvent(milestoneId));
    }

    @Test
    void autoConfirm_InRework_DoesNothing() {
        testMilestone.setStatus(MilestoneStatus.REWORK);
        testMilestone.setAutoConfirmAt(now().minusMinutes(1));

        assertFalse(milestoneService.autoConfirmMilestone(milestoneId));
        verify(stagePaymentService, never()).onMilestoneConfirmed(any());
    }

    @Test
    void autoConfirm_BeforeDeadline_DoesNothing() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        testMilestone.setAutoConfirmAt(now().plusMinutes(1));

        assertFalse(milestoneService.autoConfirmMilestone(milestoneId));
    }

    // ── disputes ────────────────────────────────────────────────────────

    @Test
    void disputeMilestone_ByCustomer_CreatesMilestoneDispute() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        MilestoneCriterion a = criterion("A", false);

        milestoneService.disputeMilestone(
                orderId, milestoneId, customerId, new DisputeMilestoneRequest("Bad job", List.of(a.getId())));

        assertEquals(MilestoneStatus.DISPUTED, testMilestone.getStatus());
        assertEquals(OrderStatus.DISPUTED, testOrder.getStatus());
        verify(orderRepository).save(testOrder);
        ArgumentCaptor<Dispute> captor = ArgumentCaptor.forClass(Dispute.class);
        verify(disputeRepository).save(captor.capture());
        assertEquals(DisputeType.MILESTONE, captor.getValue().getType());
        assertEquals(1, captor.getValue().getCriteria().size());
        verify(notificationService)
                .send(eq(brigadeId), eq(NotificationState.DISPUTE), anyString(), anyString(), anyString());
    }

    @Test
    void disputeMilestone_ByBrigadeFromRework_Allowed() {
        testMilestone.setStatus(MilestoneStatus.REWORK);

        milestoneService.disputeMilestone(orderId, milestoneId, brigadeId, new DisputeMilestoneRequest("Не согласны"));

        assertEquals(MilestoneStatus.DISPUTED, testMilestone.getStatus());
        verify(notificationService)
                .send(eq(customerId), eq(NotificationState.DISPUTE), anyString(), anyString(), anyString());
    }

    @Test
    void disputeMilestone_ByBrigadeFromSubmitted_Rejected() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);

        assertThrows(
                BusinessException.class,
                () -> milestoneService.disputeMilestone(
                        orderId, milestoneId, brigadeId, new DisputeMilestoneRequest("x")));
    }

    @Test
    void disputeMilestone_AlreadyOpen_Rejected() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        when(disputeRepository.existsByMilestoneIdAndStatusIn(eq(milestoneId), any()))
                .thenReturn(true);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> milestoneService.disputeMilestone(
                        orderId, milestoneId, customerId, new DisputeMilestoneRequest("x")));
        assertEquals(ErrorCode.DISPUTE_ALREADY_EXISTS, ex.getErrorCode());
    }

    @Test
    void disputeMilestone_UnknownCriterion_NotFound() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);

        assertThrows(
                ResourceNotFoundException.class,
                () -> milestoneService.disputeMilestone(
                        orderId,
                        milestoneId,
                        customerId,
                        new DisputeMilestoneRequest("x", List.of(UUID.randomUUID()))));
    }

    @Test
    void acceptAfterDispute_ConfirmsAndRestoresOrder() {
        testMilestone.setStatus(MilestoneStatus.DISPUTED);
        testOrder.setStatus(OrderStatus.DISPUTED);
        UUID adminId = UUID.randomUUID();

        milestoneService.acceptAfterDispute(testMilestone, adminId);

        assertEquals(MilestoneStatus.CONFIRMED, testMilestone.getStatus());
        assertEquals(OrderStatus.IN_PROGRESS, testOrder.getStatus());
        verify(eventService).record(eq(milestoneId), eq(adminId), eq(MilestoneEventType.CONFIRMED));
    }

    @Test
    void requireReworkAfterDispute_SetsDeadline() {
        testMilestone.setStatus(MilestoneStatus.DISPUTED);
        testOrder.setStatus(OrderStatus.DISPUTED);
        OffsetDateTime due = now().plusDays(5);

        milestoneService.requireReworkAfterDispute(testMilestone, due, UUID.randomUUID());

        assertEquals(MilestoneStatus.REWORK, testMilestone.getStatus());
        assertEquals(due, testMilestone.getReworkDueAt());
        assertEquals(OrderStatus.IN_PROGRESS, testOrder.getStatus());
    }

    @Test
    void decisionsRequireDisputedMilestone() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);

        assertThrows(BusinessException.class, () -> milestoneService.acceptAfterDispute(testMilestone, null));
        assertThrows(
                BusinessException.class,
                () -> milestoneService.requireReworkAfterDispute(testMilestone, now().plusDays(1), null));
    }

    @Test
    void notifyReworkOverdue_NotifiesPartiesAndAdminsOnce() {
        testMilestone.setStatus(MilestoneStatus.REWORK);
        testMilestone.setReworkDueAt(now().minusHours(1));
        User admin = User.builder().role(UserRole.ADMIN).build();
        admin.setId(UUID.randomUUID());
        when(userRepository.findByRole(UserRole.ADMIN)).thenReturn(List.of(admin));

        assertTrue(milestoneService.notifyReworkOverdue(milestoneId));
        assertFalse(milestoneService.notifyReworkOverdue(milestoneId));

        assertEquals(now(), testMilestone.getReworkOverdueNotifiedAt());
        verify(notificationService, times(3)).send(any(), any(), anyString(), anyString(), anyString());
        verify(eventService)
                .record(eq(milestoneId), isNull(), eq(MilestoneEventType.REWORK_OVERDUE), any(Object[].class));
    }

    @Test
    void notifyReworkOverdue_BeforeDeadline_DoesNothing() {
        testMilestone.setStatus(MilestoneStatus.REWORK);
        testMilestone.setReworkDueAt(now().plusHours(1));

        assertFalse(milestoneService.notifyReworkOverdue(milestoneId));
        verifyNoInteractions(notificationService);
    }

    // ── media ───────────────────────────────────────────────────────────

    @Test
    void uploadMedia_Success_StoresHashAndLinksCriterion() {
        MilestoneCriterion c = criterion("A", true);
        MockMultipartFile file = new MockMultipartFile("files", "p.jpg", "image/jpeg", new byte[] {1, 2, 3});
        minioConfig.getBuckets().setMedia("media");
        when(storageService.upload(eq("media"), any(), eq("milestones"))).thenReturn("key");
        when(storageService.getPublicUrl("media", "key")).thenReturn("url");

        milestoneService.uploadMedia(orderId, milestoneId, brigadeId, List.of(file), c.getId());

        assertEquals(1, testMilestone.getMedia().size());
        MilestoneMedia saved = testMilestone.getMedia().get(0);
        assertSame(c, saved.getCriterion());
        assertEquals("039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81", saved.getSha256());
        assertNull(saved.getExifTakenAt());
        assertEquals(now(), saved.getCreatedAt());
        verify(eventService)
                .record(eq(milestoneId), eq(brigadeId), eq(MilestoneEventType.MEDIA_UPLOADED), any(Object[].class));
    }

    @Test
    void uploadMedia_CustomerEvidenceOnSubmitted_Allowed() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        MockMultipartFile file = new MockMultipartFile("files", "p.png", "image/png", new byte[] {9});
        when(storageService.upload(any(), any(), any())).thenReturn("key");

        milestoneService.uploadMedia(orderId, milestoneId, customerId, List.of(file));

        assertEquals(1, testMilestone.getMedia().size());
    }

    @Test
    void uploadMedia_CustomerOnPending_Rejected() {
        MockMultipartFile file = new MockMultipartFile("files", "p.png", "image/png", new byte[] {9});

        assertThrows(
                BusinessException.class,
                () -> milestoneService.uploadMedia(orderId, milestoneId, customerId, List.of(file)));
    }

    @Test
    void uploadMedia_BrigadeOnSubmitted_Rejected() {
        testMilestone.setStatus(MilestoneStatus.SUBMITTED);
        MockMultipartFile file = new MockMultipartFile("files", "p.png", "image/png", new byte[] {9});

        assertThrows(
                BusinessException.class,
                () -> milestoneService.uploadMedia(orderId, milestoneId, brigadeId, List.of(file)));
    }

    @Test
    void uploadMedia_UnknownCriterion_NotFound() {
        MockMultipartFile file = new MockMultipartFile("files", "p.png", "image/png", new byte[] {9});

        assertThrows(
                ResourceNotFoundException.class,
                () -> milestoneService.uploadMedia(orderId, milestoneId, brigadeId, List.of(file), UUID.randomUUID()));
    }

    @Test
    void uploadMedia_FailsIfNotImage() {
        MultipartFile file = mock(MultipartFile.class);
        when(file.getContentType()).thenReturn("application/pdf");

        assertThrows(
                BusinessException.class,
                () -> milestoneService.uploadMedia(orderId, milestoneId, brigadeId, List.of(file)));
        verify(milestoneMediaRepository, never()).save(any());
    }

    @Test
    void submit_withoutSignedContract_rejected() {
        doThrow(new BusinessException(ErrorCode.CONTRACT_NOT_SIGNED))
                .when(contractGate)
                .requireSignedContract(any());

        BusinessException ex = assertThrows(
                BusinessException.class, () -> milestoneService.submitMilestone(orderId, milestoneId, brigadeId));
        assertEquals(ErrorCode.CONTRACT_NOT_SIGNED, ex.getErrorCode());
        assertEquals(MilestoneStatus.PENDING, testMilestone.getStatus());
    }
}
