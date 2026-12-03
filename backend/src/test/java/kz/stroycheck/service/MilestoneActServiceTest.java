package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.MilestoneActDto;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.repository.*;
import kz.stroycheck.security.OrderAccessChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.thymeleaf.context.Context;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MilestoneActServiceTest {

    @Mock
    private MilestoneActRepository actRepository;

    @Mock
    private MilestoneRepository milestoneRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ContractRepository contractRepository;

    @Mock
    private StagePaymentRepository stagePaymentRepository;

    @Mock
    private MilestoneEventRepository eventRepository;

    @Mock
    private DisputeRepository disputeRepository;

    @Mock
    private SmsVerificationRepository smsVerificationRepository;

    @Mock
    private StorageService storageService;

    @Mock
    private HtmlPdfRenderer pdfRenderer;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    private MilestoneActService service;

    private final OffsetDateTime now = OffsetDateTime.parse("2026-11-24T10:00:00+05:00");
    private User customer;
    private User brigade;
    private Order order;
    private Milestone m1;
    private Milestone m2;
    private Contract contract;

    @BeforeEach
    void setUp() {
        MinioConfig minioConfig = new MinioConfig();
        service = new MilestoneActService(
                actRepository,
                milestoneRepository,
                orderRepository,
                contractRepository,
                stagePaymentRepository,
                eventRepository,
                disputeRepository,
                smsVerificationRepository,
                storageService,
                minioConfig,
                pdfRenderer,
                orderAccessChecker,
                Clock.fixed(now.toInstant(), ZoneOffset.UTC));

        customer = User.builder()
                .fullName("Иванов Иван")
                .iin("900101300123")
                .phone("+77011112233")
                .build();
        customer.setId(UUID.randomUUID());
        brigade = User.builder()
                .fullName("Сейтов Сейткали")
                .iin("850202400456")
                .phone("+77019998877")
                .build();
        brigade.setId(UUID.randomUUID());
        order = Order.builder()
                .customer(customer)
                .brigade(brigade)
                .title("Ремонт ванной")
                .city("Алматы")
                .address("ул. Абая 1")
                .build();
        order.setId(UUID.randomUUID());

        m1 = milestone("Демонтаж", 100_000L);
        m2 = milestone("Плитка", 150_000L);
        m2.setStatus(MilestoneStatus.CONFIRMED);
        m2.setSubmittedAt(now.minusDays(3));
        m2.setConfirmedAt(now.minusDays(1));
        m2.setDueDate(LocalDate.of(2026, 12, 1));
        m2.getCriteria()
                .add(MilestoneCriterion.builder()
                        .milestone(m2)
                        .text("Швы ровные")
                        .photoRequired(true)
                        .result(CriterionResult.MET)
                        .state(CriterionState.ACTIVE)
                        .sortOrder(0)
                        .build());
        m2.getCriteria()
                .add(MilestoneCriterion.builder()
                        .milestone(m2)
                        .text("Старый текст")
                        .result(CriterionResult.PENDING)
                        .state(CriterionState.PROPOSED)
                        .sortOrder(1)
                        .build());

        contract = Contract.builder()
                .order(order)
                .number("SC-2026-000042")
                .revision(2)
                .customerFullName("Иванов Иван")
                .customerIin("900101300123")
                .brigadeFullName("Сейтов Сейткали")
                .brigadeIin("850202400456")
                .brigadeCompanyName("ИП Сейтов")
                .customerSignedAt(now.minusDays(10))
                .brigadeSignedAt(now.minusDays(9))
                .pdfSha256("abc")
                .status(ContractStatus.FULLY_SIGNED)
                .build();
        contract.setId(UUID.randomUUID());

        when(milestoneRepository.findById(m2.getId())).thenReturn(Optional.of(m2));
        when(milestoneRepository.findByOrderIdOrderBySortOrderAsc(order.getId()))
                .thenReturn(List.of(m1, m2));
        when(contractRepository.findFirstByOrderIdAndStatusOrderByCreatedAtDesc(
                        order.getId(), ContractStatus.FULLY_SIGNED))
                .thenReturn(Optional.of(contract));
        when(stagePaymentRepository.findByMilestoneId(m2.getId()))
                .thenReturn(Optional.of(StagePayment.builder()
                        .milestone(m2)
                        .amount(new BigDecimal("150000.00"))
                        .build()));
        when(eventRepository.findByMilestoneIdOrderByCreatedAtAsc(m2.getId()))
                .thenReturn(List.of(event(MilestoneEventType.CONFIRMED, customer.getId())));
        when(actRepository.findByMilestoneId(any())).thenReturn(Optional.empty());
        when(actRepository.save(any(MilestoneAct.class))).thenAnswer(i -> i.getArgument(0));
        when(pdfRenderer.render(eq("milestone_act"), any(Context.class))).thenReturn("%PDF-act".getBytes());
        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
    }

    private Milestone milestone(String title, long amount) {
        Milestone m = Milestone.builder()
                .order(order)
                .title(title)
                .amount(amount)
                .status(MilestoneStatus.PENDING)
                .media(new ArrayList<>())
                .criteria(new ArrayList<>())
                .build();
        m.setId(UUID.randomUUID());
        return m;
    }

    private MilestoneEvent event(MilestoneEventType type, UUID actor) {
        return MilestoneEvent.builder()
                .milestoneId(m2.getId())
                .actorId(actor)
                .type(type)
                .payload(Map.of())
                .createdAt(now.minusDays(1))
                .build();
    }

    // ── generate ────────────────────────────────────────────────

    @Test
    void generate_storesPdfUnderFixedKeyWithHash() {
        MilestoneAct act = service.generate(m2.getId()).orElseThrow();

        assertEquals("SC-2026-000042-2", act.getNumber(), "contract number + position of the milestone");
        assertEquals(AcceptanceMethod.MANUAL, act.getAcceptanceMethod());
        String key = "acts/" + order.getId() + "/" + m2.getId() + ".pdf";
        assertEquals(key, act.getPdfKey());
        assertEquals(HtmlPdfRenderer.sha256("%PDF-act".getBytes()), act.getSha256());
        assertEquals(now.toInstant(), act.getGeneratedAt().toInstant());
        verify(storageService).putBytes(eq("stroycheck-documents"), eq(key), any(), eq("application/pdf"));
    }

    @Test
    void generate_existingAct_isNotRegenerated() {
        MilestoneAct existing =
                MilestoneAct.builder().milestoneId(m2.getId()).number("SC-1").build();
        when(actRepository.findByMilestoneId(m2.getId())).thenReturn(Optional.of(existing));

        assertSame(existing, service.generate(m2.getId()).orElseThrow());
        verifyNoInteractions(pdfRenderer, storageService);
        verify(actRepository, never()).save(any());
    }

    @Test
    void generate_notConfirmed_noAct() {
        m2.setStatus(MilestoneStatus.SUBMITTED);

        assertTrue(service.generate(m2.getId()).isEmpty());
        verifyNoInteractions(pdfRenderer, storageService);
    }

    @Test
    void ensureActs_generatesOnlyMissingForConfirmed() {
        when(actRepository.existsByMilestoneId(m2.getId())).thenReturn(false);

        service.ensureActs(order.getId());

        verify(actRepository, times(1)).save(any());
        verify(milestoneRepository, never()).findById(m1.getId()); // m1 is not confirmed
    }

    // ── view ────────────────────────────────────────────────────

    @Test
    void view_partiesFromSignedContract_activeCriteriaOnly_amounts() {
        MilestoneActService.ActView v = service.buildView(m2, now);

        assertEquals("SC-2026-000042", v.contractNumber());
        assertEquals("ИП Сейтов (Сейтов Сейткали)", v.brigadeName());
        assertEquals(2, v.stageIndex());
        assertEquals(1, v.criteria().size(), "proposed criteria are not part of the contract");
        assertEquals("выполнен", v.criteria().get(0).result());
        assertFalse(v.amountChanged());
        assertEquals("01.12.2026", v.dueDate());
        assertEquals("Алматы, ул. Абая 1", v.workAddress());
    }

    @Test
    void view_partialDecision_showsBothAmountsAndDecision() {
        when(stagePaymentRepository.findByMilestoneId(m2.getId()))
                .thenReturn(Optional.of(StagePayment.builder()
                        .milestone(m2)
                        .amount(new BigDecimal("120000.00"))
                        .build()));
        UUID admin = UUID.randomUUID();
        when(eventRepository.findByMilestoneIdOrderByCreatedAtAsc(m2.getId()))
                .thenReturn(List.of(event(MilestoneEventType.CONFIRMED, admin)));
        Dispute d = Dispute.builder()
                .outcome(DisputeOutcome.PARTIAL)
                .resolutionNotes("Швы переделаны частично")
                .resolvedAt(now.minusDays(1))
                .status(DisputeStatus.RESOLVED)
                .build();
        d.setId(UUID.fromString("abcdef12-0000-0000-0000-000000000000"));
        when(disputeRepository.findFirstByMilestoneIdAndTypeAndStatusOrderByResolvedAtDesc(
                        m2.getId(), DisputeType.MILESTONE, DisputeStatus.RESOLVED))
                .thenReturn(Optional.of(d));

        MilestoneActService.ActView v = service.buildView(m2, now);

        assertTrue(v.amountChanged());
        assertTrue(v.contractAmount().startsWith("150"));
        assertTrue(v.payableAmount().startsWith("120"));
        assertEquals(AcceptanceMethod.DISPUTE, v.acceptanceMethod());
        assertTrue(v.disputeNote().contains("ABCDEF12"));
        assertTrue(v.disputeNote().contains("уменьшенной суммой"));
        assertTrue(v.disputeNote().contains("Швы переделаны частично"));
    }

    @Test
    void view_autoAcceptance() {
        when(eventRepository.findByMilestoneIdOrderByCreatedAtAsc(m2.getId()))
                .thenReturn(List.of(event(MilestoneEventType.AUTO_CONFIRMED, null)));

        MilestoneActService.ActView v = service.buildView(m2, now);

        assertEquals(AcceptanceMethod.AUTO, v.acceptanceMethod());
        assertTrue(v.acceptanceText().contains("48 часов"));
    }

    @Test
    void view_signaturesOfCurrentRevisionOnly() {
        SmsVerification old = SmsVerification.builder()
                .user(customer)
                .phone("+77011112233")
                .verifiedAt(now.minusDays(20))
                .contractRevision(1)
                .documentSha256("old")
                .build();
        SmsVerification c = SmsVerification.builder()
                .user(customer)
                .phone("+77011112233")
                .verifiedAt(now.minusDays(10))
                .contractRevision(2)
                .documentSha256("abc")
                .build();
        SmsVerification b = SmsVerification.builder()
                .user(brigade)
                .phone("+77019998877")
                .verifiedAt(now.minusDays(9))
                .contractRevision(2)
                .documentSha256("abc")
                .build();
        when(smsVerificationRepository.findByContractIdAndVerifiedAtIsNotNullOrderByVerifiedAtAsc(contract.getId()))
                .thenReturn(List.of(old, c, b));

        List<MilestoneActService.SignatureView> s = service.buildView(m2, now).signatures();

        assertEquals(2, s.size());
        assertEquals("Заказчик", s.get(0).party());
        assertEquals("***2233", s.get(0).phone());
        assertEquals("Подрядчик", s.get(1).party());
    }

    @Test
    void view_withoutSignedContract_usesOrderParties() {
        when(contractRepository.findFirstByOrderIdAndStatusOrderByCreatedAtDesc(
                        order.getId(), ContractStatus.FULLY_SIGNED))
                .thenReturn(Optional.empty());

        MilestoneActService.ActView v = service.buildView(m2, now);

        assertTrue(v.number().startsWith("ORD-"));
        assertEquals("Сейтов Сейткали", v.brigadeName());
        assertTrue(v.signatures().isEmpty());
    }

    @Test
    void view_photoWarningsAndThumbnail() throws Exception {
        BufferedImage img = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream jpg = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", jpg);
        when(storageService.downloadBytes("stroycheck-media", "milestones/a.jpg"))
                .thenReturn(jpg.toByteArray());
        when(storageService.downloadBytes("stroycheck-media", "milestones/b.webp"))
                .thenReturn(new byte[] {1, 2, 3});

        m2.getMedia()
                .add(MilestoneMedia.builder()
                        .fileKey("milestones/a.jpg")
                        .mediaType(MediaType.PHOTO)
                        .createdAt(now.minusDays(3))
                        .exifTakenAt(now.minusDays(5))
                        .sha256("h1")
                        .build());
        m2.getMedia()
                .add(MilestoneMedia.builder()
                        .fileKey("milestones/b.webp")
                        .mediaType(MediaType.PHOTO)
                        .createdAt(now.minusDays(3))
                        .sha256("h2")
                        .build());

        List<MilestoneActService.PhotoView> photos = service.buildView(m2, now).photos();

        assertTrue(photos.get(0).thumbnail().startsWith("data:image/jpeg;base64,"));
        assertTrue(photos.get(0).warning().contains("24"));
        assertNull(photos.get(1).thumbnail(), "WebP cannot be read by ImageIO");
        assertTrue(photos.get(1).warning().contains("EXIF"));
    }

    // ── queries ─────────────────────────────────────────────────

    @Test
    void listForOrder_inMilestoneOrder() {
        MilestoneAct a2 =
                MilestoneAct.builder().milestoneId(m2.getId()).number("SC-2").build();
        MilestoneAct a1 =
                MilestoneAct.builder().milestoneId(m1.getId()).number("SC-1").build();
        when(actRepository.findByMilestoneIdIn(any())).thenReturn(List.of(a2, a1));

        List<MilestoneActDto> acts = service.listForOrder(order.getId(), customer.getId());

        assertEquals(
                List.of("SC-1", "SC-2"),
                acts.stream().map(MilestoneActDto::number).toList());
        assertEquals("Демонтаж", acts.get(0).milestoneTitle());
        verify(orderAccessChecker).checkAccess(order, customer.getId());
    }

    @Test
    void pdfUrl_confirmedWithoutAct_isGenerating() {
        BusinessException ex = assertThrows(
                BusinessException.class, () -> service.getPdfUrl(order.getId(), m2.getId(), customer.getId()));
        assertEquals(ErrorCode.ACT_GENERATING, ex.getErrorCode());
    }

    @Test
    void pdfUrl_notAccepted_notFound() {
        when(milestoneRepository.findById(m1.getId())).thenReturn(Optional.of(m1));

        BusinessException ex = assertThrows(
                BusinessException.class, () -> service.getPdfUrl(order.getId(), m1.getId(), customer.getId()));
        assertEquals(ErrorCode.ACT_NOT_FOUND, ex.getErrorCode());
    }

    @Test
    void pdfUrl_presigned() {
        when(actRepository.findByMilestoneId(m2.getId()))
                .thenReturn(Optional.of(MilestoneAct.builder()
                        .milestoneId(m2.getId())
                        .pdfKey("acts/k.pdf")
                        .build()));
        when(storageService.getPresignedUrl("stroycheck-documents", "acts/k.pdf"))
                .thenReturn("http://act");

        assertEquals("http://act", service.getPdfUrl(order.getId(), m2.getId(), customer.getId()));
    }

    @Test
    void pdfUrl_milestoneOfAnotherOrder_notFound() {
        assertThrows(Exception.class, () -> service.getPdfUrl(UUID.randomUUID(), m2.getId(), customer.getId()));
    }
}
