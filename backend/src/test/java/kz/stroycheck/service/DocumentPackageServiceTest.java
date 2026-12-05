package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.repository.*;
import kz.stroycheck.security.OrderAccessChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.thymeleaf.context.Context;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DocumentPackageServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderAccessChecker orderAccessChecker;

    @Mock
    private ContractRepository contractRepository;

    @Mock
    private ContractChangeRepository contractChangeRepository;

    @Mock
    private MilestoneRepository milestoneRepository;

    @Mock
    private MilestoneActRepository actRepository;

    @Mock
    private MilestoneActService actService;

    @Mock
    private MilestoneEventRepository eventRepository;

    @Mock
    private StagePaymentRepository stagePaymentRepository;

    @Mock
    private StorageService storageService;

    @Mock
    private HtmlPdfRenderer pdfRenderer;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private DocumentPackageService service;
    private Order order;
    private User customer;
    private Contract contract;
    private Milestone m1;

    @BeforeEach
    void setUp() {
        service = new DocumentPackageService(
                orderRepository,
                orderAccessChecker,
                contractRepository,
                contractChangeRepository,
                milestoneRepository,
                actRepository,
                actService,
                eventRepository,
                stagePaymentRepository,
                storageService,
                new MinioConfig(),
                pdfRenderer,
                redisTemplate,
                Clock.systemUTC());

        customer = User.builder().build();
        customer.setId(UUID.randomUUID());
        User brigade = User.builder().build();
        brigade.setId(UUID.randomUUID());
        order = Order.builder()
                .customer(customer)
                .brigade(brigade)
                .title("Ремонт ванной")
                .build();
        order.setId(UUID.randomUUID());

        contract = Contract.builder()
                .order(order)
                .number("SC-2026-000042")
                .revision(2)
                .status(ContractStatus.FULLY_SIGNED)
                .signedPdfKey("contracts/c/signed-r2.pdf")
                .build();
        contract.setId(UUID.randomUUID());

        m1 = Milestone.builder()
                .order(order)
                .title("Плитка: санузел")
                .status(MilestoneStatus.CONFIRMED)
                .media(new ArrayList<>())
                .criteria(new ArrayList<>())
                .build();
        m1.setId(UUID.randomUUID());
        m1.getMedia()
                .add(MilestoneMedia.builder()
                        .milestone(m1)
                        .fileKey("milestones/p1.JPG")
                        .mediaType(MediaType.PHOTO)
                        .build());

        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        when(contractRepository.findFirstByOrderIdAndStatusOrderByCreatedAtDesc(
                        order.getId(), ContractStatus.FULLY_SIGNED))
                .thenReturn(Optional.of(contract));
        when(milestoneRepository.findByOrderIdOrderBySortOrderAsc(order.getId()))
                .thenReturn(List.of(m1));
        when(actRepository.findByMilestoneIdIn(any()))
                .thenReturn(List.of(MilestoneAct.builder()
                        .milestoneId(m1.getId())
                        .number("SC-2026-000042-1")
                        .pdfKey("acts/o/m1.pdf")
                        .build()));
        when(stagePaymentRepository.findByOrderId(order.getId()))
                .thenReturn(List.of(StagePayment.builder()
                        .milestone(m1)
                        .amount(BigDecimal.TEN)
                        .receiptKey("receipts/r1.png")
                        .build()));
        when(eventRepository.findByOrderId(order.getId()))
                .thenReturn(List.of(MilestoneEvent.builder()
                        .milestoneId(m1.getId())
                        .actorId(customer.getId())
                        .type(MilestoneEventType.CONFIRMED)
                        .payload(Map.of())
                        .createdAt(OffsetDateTime.now())
                        .build()));
        when(contractChangeRepository.findByContractIdOrderByCreatedAtAsc(contract.getId()))
                .thenReturn(List.of());
        when(pdfRenderer.render(eq("order_journal"), any(Context.class))).thenReturn("%PDF-journal".getBytes());
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(anyString())).thenReturn(1L);
        when(storageService.download(anyString(), anyString()))
                .thenAnswer(i -> new ByteArrayInputStream(("content of " + i.getArgument(1)).getBytes()));
    }

    // ── prepare ─────────────────────────────────────────────────

    @Test
    void prepare_collectsAllDocuments() {
        DocumentPackageService.DocumentPackage pkg = service.prepare(order.getId(), customer.getId());

        assertEquals("stroycheck-SC-2026-000042.zip", pkg.fileName());
        List<String> names =
                pkg.entries().stream().map(DocumentPackageService.Entry::name).toList();
        assertEquals(
                List.of(
                        "contract.pdf",
                        "acts/SC-2026-000042-1.pdf",
                        "receipts/1-Плитка__санузел.png",
                        "photos/1-Плитка__санузел/1.jpg",
                        "journal.pdf"),
                names);
        assertEquals("contracts/c/signed-r2.pdf", pkg.entries().get(0).key(), "the signed copy goes into the package");
        verify(actService).ensureActs(order.getId());
        verify(orderAccessChecker).checkAccess(order, customer.getId());
    }

    @Test
    void prepare_withoutSignedContract_unavailable() {
        when(contractRepository.findFirstByOrderIdAndStatusOrderByCreatedAtDesc(
                        order.getId(), ContractStatus.FULLY_SIGNED))
                .thenReturn(Optional.empty());

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.prepare(order.getId(), customer.getId()));
        assertEquals(ErrorCode.CONTRACT_NOT_SIGNED, ex.getErrorCode());
        verify(valueOperations, never()).increment(anyString()); // the limit is not spent
    }

    @Test
    void prepare_signedCopyNotReady_generating() {
        contract.setSignedPdfKey(null);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.prepare(order.getId(), customer.getId()));
        assertEquals(ErrorCode.CONTRACT_PDF_GENERATING, ex.getErrorCode());
    }

    @Test
    void prepare_rateLimited() {
        when(valueOperations.increment(anyString())).thenReturn(6L);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service.prepare(order.getId(), customer.getId()));
        assertEquals(ErrorCode.DOCUMENTS_RATE_LIMITED, ex.getErrorCode());
        verifyNoInteractions(actService);
    }

    @Test
    void prepare_stranger_forbidden() {
        UUID stranger = UUID.randomUUID();
        doThrow(new ForbiddenException("no")).when(orderAccessChecker).checkAccess(order, stranger);

        assertThrows(ForbiddenException.class, () -> service.prepare(order.getId(), stranger));
    }

    // ── write ───────────────────────────────────────────────────

    @Test
    void write_streamsFilesAndManifestWithHashes() throws Exception {
        DocumentPackageService.DocumentPackage pkg = service.prepare(order.getId(), customer.getId());
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        service.write(pkg, out);

        Map<String, byte[]> files = unzip(out.toByteArray());
        assertEquals(6, files.size());
        assertArrayEquals("content of contracts/c/signed-r2.pdf".getBytes(), files.get("contract.pdf"));
        assertArrayEquals("%PDF-journal".getBytes(), files.get("journal.pdf"));

        String manifest = new String(files.get("manifest.txt"), StandardCharsets.UTF_8);
        assertTrue(manifest.contains("SC-2026-000042"));
        for (Map.Entry<String, byte[]> f : files.entrySet()) {
            if (!f.getKey().equals("manifest.txt")) {
                assertTrue(manifest.contains(HtmlPdfRenderer.sha256(f.getValue()) + "  " + f.getKey()), f.getKey());
            }
        }
    }

    @Test
    void write_missingObject_listedInManifestArchiveStaysValid() throws Exception {
        when(storageService.download(anyString(), eq("receipts/r1.png")))
                .thenThrow(new BusinessException(ErrorCode.STORAGE_UPLOAD_FAILED));
        DocumentPackageService.DocumentPackage pkg = service.prepare(order.getId(), customer.getId());
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        service.write(pkg, out);

        Map<String, byte[]> files = unzip(out.toByteArray());
        assertFalse(files.containsKey("receipts/1-Плитка__санузел.png"));
        assertTrue(files.containsKey("photos/1-Плитка__санузел/1.jpg"));
        String manifest = new String(files.get("manifest.txt"), StandardCharsets.UTF_8);
        assertTrue(manifest.contains("ФАЙЛ НЕДОСТУПЕН"));
        assertTrue(manifest.contains("receipts/1-Плитка__санузел.png"));
    }

    // ── helpers ─────────────────────────────────────────────────

    @Test
    void safeNameAndExtension() {
        assertEquals("a_b_c", DocumentPackageService.safeName("a/b:c"));
        assertEquals("untitled", DocumentPackageService.safeName("  "));
        assertEquals(".pdf", DocumentPackageService.extension("x/y.PDF"));
        assertEquals("", DocumentPackageService.extension("x.y/noext"));
    }

    private static Map<String, byte[]> unzip(byte[] zip) throws Exception {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                files.put(e.getName(), in.readAllBytes());
            }
        }
        return files;
    }
}
