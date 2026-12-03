package kz.stroycheck.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.ContractChangeRepository;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.repository.MilestoneActRepository;
import kz.stroycheck.repository.MilestoneEventRepository;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.security.OrderAccessChecker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.context.Context;

/**
 * Document package of an order (TZ-3, section 7): a ZIP with the signed contract, all acts, payment receipts,
 * the journal (milestone events and contract history) as PDF, full-size photos and a manifest with SHA-256.
 * <p>
 * {@link #prepare} runs in a transaction: checks access and the signed contract, generates missing acts, renders
 * the journal and collects object keys. {@link #write} then streams objects from MinIO into the ZIP without
 * holding the whole archive in memory.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentPackageService {

    static final int DOWNLOADS_PER_HOUR = 5;

    private final OrderRepository orderRepository;
    private final OrderAccessChecker orderAccessChecker;
    private final ContractRepository contractRepository;
    private final ContractChangeRepository contractChangeRepository;
    private final MilestoneRepository milestoneRepository;
    private final MilestoneActRepository actRepository;
    private final MilestoneActService actService;
    private final MilestoneEventRepository eventRepository;
    private final StagePaymentRepository stagePaymentRepository;
    private final StorageService storageService;
    private final MinioConfig minioConfig;
    private final HtmlPdfRenderer pdfRenderer;
    private final StringRedisTemplate redisTemplate;
    private final Clock clock;

    /** A file of the archive: either an object in MinIO or bytes rendered in advance. */
    public record Entry(String name, String bucket, String key, byte[] bytes) {
        static Entry object(String name, String bucket, String key) {
            return new Entry(name, bucket, key, null);
        }

        static Entry bytes(String name, byte[] bytes) {
            return new Entry(name, null, null, bytes);
        }
    }

    public record DocumentPackage(String fileName, String orderTitle, String contractNumber, List<Entry> entries) {}

    // ── Prepare ─────────────────────────────────────────────────

    @Transactional
    public DocumentPackage prepare(UUID orderId, UUID userId) {
        Order order = orderRepository
                .findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
        orderAccessChecker.checkAccess(order, userId);

        Contract contract = contractRepository
                .findFirstByOrderIdAndStatusOrderByCreatedAtDesc(orderId, ContractStatus.FULLY_SIGNED)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.CONTRACT_NOT_SIGNED,
                        "The document package is available after the contract is signed"));
        if (contract.getSignedPdfKey() == null) {
            throw new BusinessException(
                    ErrorCode.CONTRACT_PDF_GENERATING, "The signed copy of the contract is being generated");
        }
        checkRateLimit(userId);

        actService.ensureActs(orderId);

        String documents = minioConfig.getBuckets().getDocuments();
        String media = minioConfig.getBuckets().getMedia();
        List<Entry> entries = new ArrayList<>();
        entries.add(Entry.object("contract.pdf", documents, contract.getSignedPdfKey()));

        List<Milestone> milestones = milestoneRepository.findByOrderIdOrderBySortOrderAsc(orderId);
        Map<UUID, MilestoneAct> acts =
                actRepository
                        .findByMilestoneIdIn(
                                milestones.stream().map(Milestone::getId).toList())
                        .stream()
                        .collect(Collectors.toMap(MilestoneAct::getMilestoneId, a -> a));
        Map<UUID, StagePayment> payments = stagePaymentRepository.findByOrderId(orderId).stream()
                .collect(Collectors.toMap(p -> p.getMilestone().getId(), p -> p));

        for (int i = 0; i < milestones.size(); i++) {
            Milestone m = milestones.get(i);
            String stage = (i + 1) + "-" + safeName(m.getTitle());
            MilestoneAct act = acts.get(m.getId());
            if (act != null) {
                entries.add(Entry.object("acts/" + safeName(act.getNumber()) + ".pdf", documents, act.getPdfKey()));
            }
            StagePayment payment = payments.get(m.getId());
            if (payment != null && payment.getReceiptKey() != null) {
                entries.add(Entry.object(
                        "receipts/" + stage + extension(payment.getReceiptKey()), documents, payment.getReceiptKey()));
            }
            int n = 0;
            for (MilestoneMedia photo : m.getMedia()) {
                n++;
                entries.add(Entry.object(
                        "photos/" + stage + "/" + n + extension(photo.getFileKey()), media, photo.getFileKey()));
            }
        }

        entries.add(Entry.bytes("journal.pdf", renderJournal(order, contract, milestones)));

        String fileName = "stroycheck-" + safeName(contract.getNumber()) + ".zip";
        log.info("Document package prepared: orderId={}, userId={}, files={}", orderId, userId, entries.size());
        return new DocumentPackage(fileName, order.getTitle(), contract.getNumber(), entries);
    }

    // ── Write ───────────────────────────────────────────────────

    /**
     * Streams the archive. Every file is hashed while copied; manifest.txt with the SHA-256 of every file is the
     * last entry. A file that cannot be read is listed in the manifest as missing instead of breaking the archive.
     */
    public void write(DocumentPackage pkg, OutputStream out) throws IOException {
        StringBuilder manifest = new StringBuilder()
                .append("StroyCheck KZ — пакет документов\n")
                .append("Заказ: ")
                .append(pkg.orderTitle())
                .append('\n')
                .append("Договор: ")
                .append(pkg.contractNumber())
                .append('\n')
                .append("Сформирован: ")
                .append(MilestoneActService.fmt(OffsetDateTime.now(clock)))
                .append(" (Asia/Almaty)\n\n")
                .append("SHA-256                                                           Файл\n");

        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Entry e : pkg.entries()) {
                String hash;
                if (e.bytes() != null) {
                    zip.putNextEntry(new ZipEntry(e.name()));
                    hash = copy(e.bytes(), zip);
                } else {
                    // the object is opened before the entry is created: a missing file leaves no broken entry
                    InputStream in;
                    try {
                        in = storageService.download(e.bucket(), e.key());
                    } catch (Exception ex) {
                        log.error("Document package: cannot read {} ({}/{})", e.name(), e.bucket(), e.key(), ex);
                        manifest.append(String.format("%-64s  %s", "ФАЙЛ НЕДОСТУПЕН", e.name()))
                                .append('\n');
                        continue;
                    }
                    try (in) {
                        zip.putNextEntry(new ZipEntry(e.name()));
                        hash = copy(in, zip);
                    }
                }
                zip.closeEntry();
                manifest.append(hash).append("  ").append(e.name()).append('\n');
            }
            zip.putNextEntry(new ZipEntry("manifest.txt"));
            zip.write(manifest.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    private static String copy(InputStream in, OutputStream zip) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = in.read(buffer)) != -1) {
            digest.update(buffer, 0, read);
            zip.write(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String copy(byte[] bytes, OutputStream zip) throws IOException {
        zip.write(bytes);
        return HtmlPdfRenderer.sha256(bytes);
    }

    // ── Journal ─────────────────────────────────────────────────

    public record JournalRow(String time, String stage, String actor, String event, String details) {}

    byte[] renderJournal(Order order, Contract contract, List<Milestone> milestones) {
        Map<UUID, String> stageNames = new HashMap<>();
        for (int i = 0; i < milestones.size(); i++) {
            stageNames.put(
                    milestones.get(i).getId(),
                    (i + 1) + ". " + milestones.get(i).getTitle());
        }

        List<JournalRow> events = eventRepository.findByOrderId(order.getId()).stream()
                .map(e -> new JournalRow(
                        MilestoneActService.fmt(e.getCreatedAt()),
                        stageNames.getOrDefault(e.getMilestoneId(), "—"),
                        actor(order, e.getActorId()),
                        EVENT_LABELS.getOrDefault(e.getType(), e.getType().name()),
                        details(e.getPayload())))
                .toList();

        List<JournalRow> contractRows =
                contractChangeRepository.findByContractIdOrderByCreatedAtAsc(contract.getId()).stream()
                        .map(c -> new JournalRow(
                                MilestoneActService.fmt(c.getCreatedAt()),
                                "ред. " + c.getRevision(),
                                partyLabel(c.getAuthorRole()),
                                CHANGE_LABELS.getOrDefault(
                                        c.getAction(), c.getAction().name()),
                                changeDetails(c)))
                        .toList();

        Context context = new Context(new Locale("ru"));
        context.setVariable("orderTitle", order.getTitle());
        context.setVariable("contractNumber", contract.getNumber());
        context.setVariable("generatedAt", MilestoneActService.fmt(OffsetDateTime.now(clock)));
        context.setVariable("events", events);
        context.setVariable("contractRows", contractRows);
        return pdfRenderer.render("order_journal", context);
    }

    static final Map<MilestoneEventType, String> EVENT_LABELS = Map.ofEntries(
            Map.entry(MilestoneEventType.MEDIA_UPLOADED, "Загружено фото"),
            Map.entry(MilestoneEventType.SUBMITTED, "Этап сдан"),
            Map.entry(MilestoneEventType.REVIEWED, "Проверка по критериям"),
            Map.entry(MilestoneEventType.CONFIRMED, "Этап принят"),
            Map.entry(MilestoneEventType.AUTO_CONFIRMED, "Этап принят автоматически (48 ч)"),
            Map.entry(MilestoneEventType.REWORK_REQUESTED, "Отправлен на доработку"),
            Map.entry(MilestoneEventType.REWORK_OVERDUE, "Срок доработки истёк"),
            Map.entry(MilestoneEventType.DISPUTE_OPENED, "Открыт спор"),
            Map.entry(MilestoneEventType.DISPUTE_RESOLVED, "Спор решён"),
            Map.entry(MilestoneEventType.PAYMENT_DUE, "Этап к оплате"),
            Map.entry(MilestoneEventType.PAYMENT_MARKED_PAID, "Заказчик отметил оплату"),
            Map.entry(MilestoneEventType.PAYMENT_CONFIRMED, "Получение оплаты подтверждено"),
            Map.entry(MilestoneEventType.PAYMENT_DISPUTED, "Бригада сообщила, что оплаты нет"),
            Map.entry(MilestoneEventType.PAYMENT_AMOUNT_CHANGED, "Сумма оплаты изменена"));

    static final Map<ContractChangeAction, String> CHANGE_LABELS = Map.of(
            ContractChangeAction.CREATED, "Договор создан",
            ContractChangeAction.EDITED, "Договор изменён",
            ContractChangeAction.APPROVED, "Версия согласована",
            ContractChangeAction.REOPENED, "Возвращён на доработку",
            ContractChangeAction.SIGNED, "Подписан SMS-кодом");

    private static String actor(Order order, UUID actorId) {
        if (actorId == null) return "Система";
        if (actorId.equals(order.getCustomer().getId())) return "Заказчик";
        if (order.getBrigade() != null && actorId.equals(order.getBrigade().getId())) return "Бригада";
        return "Администратор";
    }

    private static String partyLabel(ContractParty party) {
        return switch (party) {
            case CUSTOMER -> "Заказчик";
            case BRIGADE -> "Бригада";
            case SYSTEM -> "Система";
        };
    }

    private static String details(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) return "";
        return payload.entrySet().stream()
                .map(e -> e.getKey() + ": " + e.getValue())
                .collect(Collectors.joining("; "));
    }

    private static String changeDetails(ContractChange c) {
        List<String> parts = new ArrayList<>();
        if (c.getChanges() != null) {
            for (Map<String, String> f : c.getChanges()) {
                String field = ContractWorkflowService.FIELD_LABELS.getOrDefault(f.get("field"), f.get("field"));
                parts.add(field + ": «" + nvl(f.get("oldValue")) + "» -> «" + nvl(f.get("newValue")) + "»");
            }
        }
        if (c.getComment() != null) {
            parts.add("комментарий: " + c.getComment());
        }
        return String.join("; ", parts);
    }

    // ── Helpers ─────────────────────────────────────────────────

    private void checkRateLimit(UUID userId) {
        String key = "rate_limit:documents:" + userId;
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, Duration.ofHours(1));
        }
        if (count != null && count > DOWNLOADS_PER_HOUR) {
            throw new BusinessException(ErrorCode.DOCUMENTS_RATE_LIMITED);
        }
    }

    /** File name safe for ZIP readers on every OS; Cyrillic is kept. */
    static String safeName(String s) {
        if (s == null || s.isBlank()) return "untitled";
        String cleaned = s.trim().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").replaceAll("\\s+", "_");
        return cleaned.length() > 60 ? cleaned.substring(0, 60) : cleaned;
    }

    static String extension(String key) {
        int dot = key == null ? -1 : key.lastIndexOf('.');
        int slash = key == null ? -1 : key.lastIndexOf('/');
        if (dot <= slash || key.length() - dot > 6) return "";
        return key.substring(dot).toLowerCase(Locale.ROOT);
    }

    private static String nvl(String s) {
        return s == null ? "—" : s;
    }
}
