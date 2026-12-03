package kz.stroycheck.service;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.MilestoneActDto;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.ContractRepository;
import kz.stroycheck.repository.DisputeRepository;
import kz.stroycheck.repository.MilestoneActRepository;
import kz.stroycheck.repository.MilestoneEventRepository;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.SmsVerificationRepository;
import kz.stroycheck.repository.StagePaymentRepository;
import kz.stroycheck.security.OrderAccessChecker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.context.Context;

/**
 * Acts of completed work per milestone (TZ-3, section 6).
 * <ul>
 *   <li>Generated once, after the milestone is CONFIRMED (manually, automatically after 48 h or by a dispute
 *       decision). A repeated event or call returns the existing act; the PDF is never overwritten.</li>
 *   <li>The act contains the parties and the signed contract, both amounts (by contract and payable after a
 *       PARTIAL decision), criteria with results, photo thumbnails with dates and SHA-256, how the milestone was
 *       accepted and the SMS signatures of the contract.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MilestoneActService {

    static final ZoneId ZONE = ZoneId.of("Asia/Almaty");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final int THUMBNAIL_WIDTH = 220;
    private static final Duration EXIF_TOLERANCE = Duration.ofHours(24);

    private final MilestoneActRepository actRepository;
    private final MilestoneRepository milestoneRepository;
    private final OrderRepository orderRepository;
    private final ContractRepository contractRepository;
    private final StagePaymentRepository stagePaymentRepository;
    private final MilestoneEventRepository eventRepository;
    private final DisputeRepository disputeRepository;
    private final SmsVerificationRepository smsVerificationRepository;
    private final StorageService storageService;
    private final MinioConfig minioConfig;
    private final HtmlPdfRenderer pdfRenderer;
    private final OrderAccessChecker orderAccessChecker;
    private final Clock clock;

    // ── View model printed by milestone_act.html ────────────────

    public record ActView(
            String number,
            String date,
            String contractNumber,
            String contractDate,
            String orderTitle,
            String workAddress,
            String customerName,
            String customerIin,
            String brigadeName,
            String brigadeIin,
            int stageIndex,
            String stageTitle,
            String stageDescription,
            String dueDate,
            String submittedAt,
            String confirmedAt,
            String contractAmount,
            String payableAmount,
            boolean amountChanged,
            String disputeNote,
            List<CriterionView> criteria,
            int reworkCount,
            List<PhotoView> photos,
            AcceptanceMethod acceptanceMethod,
            String acceptanceText,
            List<SignatureView> signatures,
            String contractSha256) {}

    public record CriterionView(String text, boolean photoRequired, String result, String comment) {}

    public record PhotoView(
            String thumbnail, String criterion, String takenAt, String uploadedAt, String sha256, String warning) {}

    public record SignatureView(String party, String signedAt, String phone, String documentSha256) {}

    // ── Generation ──────────────────────────────────────────────

    /**
     * Generates the act of a CONFIRMED milestone, or returns the existing one. Returns empty if the milestone is
     * not confirmed (e.g. a stale event).
     */
    @Transactional
    public Optional<MilestoneAct> generate(UUID milestoneId) {
        Optional<MilestoneAct> existing = actRepository.findByMilestoneId(milestoneId);
        if (existing.isPresent()) {
            log.info(
                    "Act for milestone {} already exists: {}",
                    milestoneId,
                    existing.get().getNumber());
            return existing;
        }
        Milestone m = milestoneRepository.findById(milestoneId).orElse(null);
        if (m == null || m.getStatus() != MilestoneStatus.CONFIRMED) {
            log.warn("Milestone {} is not confirmed, no act is generated", milestoneId);
            return Optional.empty();
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        ActView view = buildView(m, now);
        Context context = new Context(new Locale("ru"));
        context.setVariable("act", view);
        byte[] pdf = pdfRenderer.render("milestone_act", context);

        String key = "acts/" + m.getOrder().getId() + "/" + m.getId() + ".pdf";
        storageService.putBytes(minioConfig.getBuckets().getDocuments(), key, pdf, "application/pdf");

        MilestoneAct act = actRepository.save(MilestoneAct.builder()
                .milestoneId(m.getId())
                .number(view.number())
                .acceptanceMethod(view.acceptanceMethod())
                .pdfKey(key)
                .sha256(HtmlPdfRenderer.sha256(pdf))
                .generatedAt(now)
                .build());
        log.info("Act {} generated for milestone {} ({})", act.getNumber(), m.getId(), act.getAcceptanceMethod());
        return Optional.of(act);
    }

    /** Generates the missing acts of all confirmed milestones of an order (old orders, lost events). */
    @Transactional
    public void ensureActs(UUID orderId) {
        for (Milestone m : milestoneRepository.findByOrderIdOrderBySortOrderAsc(orderId)) {
            if (m.getStatus() == MilestoneStatus.CONFIRMED && !actRepository.existsByMilestoneId(m.getId())) {
                generate(m.getId());
            }
        }
    }

    // ── Queries ─────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<MilestoneActDto> listForOrder(UUID orderId, UUID userId) {
        checkAccess(orderId, userId);
        List<Milestone> milestones = milestoneRepository.findByOrderIdOrderBySortOrderAsc(orderId);
        Map<UUID, Milestone> byId = milestones.stream().collect(Collectors.toMap(Milestone::getId, x -> x));
        return actRepository.findByMilestoneIdIn(byId.keySet()).stream()
                .sorted(Comparator.comparing(a -> milestones.indexOf(byId.get(a.getMilestoneId()))))
                .map(a -> toDto(a, byId.get(a.getMilestoneId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public String getPdfUrl(UUID orderId, UUID milestoneId, UUID userId) {
        checkAccess(orderId, userId);
        Milestone m = milestoneRepository
                .findById(milestoneId)
                .filter(x -> x.getOrder().getId().equals(orderId))
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.MILESTONE_NOT_FOUND));
        MilestoneAct act = actRepository
                .findByMilestoneId(m.getId())
                .orElseThrow(() -> new BusinessException(
                        m.getStatus() == MilestoneStatus.CONFIRMED
                                ? ErrorCode.ACT_GENERATING
                                : ErrorCode.ACT_NOT_FOUND));
        return storageService.getPresignedUrl(minioConfig.getBuckets().getDocuments(), act.getPdfKey());
    }

    static MilestoneActDto toDto(MilestoneAct a, Milestone m) {
        return new MilestoneActDto(
                a.getId(),
                a.getMilestoneId(),
                m != null ? m.getTitle() : null,
                a.getNumber(),
                a.getAcceptanceMethod(),
                a.getSha256(),
                a.getGeneratedAt());
    }

    // ── View building ───────────────────────────────────────────

    ActView buildView(Milestone m, OffsetDateTime now) {
        Order order = m.getOrder();
        List<Milestone> all = milestoneRepository.findByOrderIdOrderBySortOrderAsc(order.getId());
        int index = indexOf(all, m) + 1;
        Contract contract = contractRepository
                .findFirstByOrderIdAndStatusOrderByCreatedAtDesc(order.getId(), ContractStatus.FULLY_SIGNED)
                .orElse(null);

        String contractNumber = contract != null ? contract.getNumber() : null;
        String number = (contractNumber != null
                        ? contractNumber
                        : "ORD-" + order.getId().toString().substring(0, 8)) + "-" + index;

        BigDecimal payable = stagePaymentRepository
                .findByMilestoneId(m.getId())
                .map(StagePayment::getAmount)
                .orElse(m.getAmount() != null ? BigDecimal.valueOf(m.getAmount()) : null);
        boolean amountChanged =
                payable != null && m.getAmount() != null && payable.compareTo(BigDecimal.valueOf(m.getAmount())) != 0;

        List<MilestoneEvent> events = eventRepository.findByMilestoneIdOrderByCreatedAtAsc(m.getId());
        Acceptance acceptance = acceptance(m, events);

        String disputeNote = null;
        if (acceptance.dispute() != null) {
            Dispute d = acceptance.dispute();
            disputeNote = "Решение по спору № " + shortId(d.getId()) + " от " + fmt(d.getResolvedAt()) + ": "
                    + (d.getOutcome() == DisputeOutcome.PARTIAL ? "этап принят с уменьшенной суммой" : "этап принят")
                    + ". Обоснование: " + d.getResolutionNotes();
        }

        return new ActView(
                number,
                fmtDate(now),
                contractNumber,
                contract != null ? fmt(latest(contract.getCustomerSignedAt(), contract.getBrigadeSignedAt())) : null,
                order.getTitle(),
                joinNonBlank(order.getCity(), order.getAddress()),
                contract != null
                        ? contract.getCustomerFullName()
                        : order.getCustomer().getFullName(),
                contract != null
                        ? contract.getCustomerIin()
                        : order.getCustomer().getIin(),
                contract != null
                        ? (contract.getBrigadeCompanyName() != null
                                ? contract.getBrigadeCompanyName() + " (" + contract.getBrigadeFullName() + ")"
                                : contract.getBrigadeFullName())
                        : order.getBrigade().getFullName(),
                contract != null ? contract.getBrigadeIin() : order.getBrigade().getIin(),
                index,
                m.getTitle(),
                m.getDescription(),
                m.getDueDate() != null ? m.getDueDate().format(DATE) : null,
                fmt(m.getSubmittedAt()),
                fmt(m.getConfirmedAt()),
                money(m.getAmount() != null ? BigDecimal.valueOf(m.getAmount()) : null),
                money(payable),
                amountChanged,
                disputeNote,
                criteria(m),
                m.getReworkCount() != null ? m.getReworkCount() : 0,
                photos(m),
                acceptance.method(),
                acceptance.text(),
                contract != null ? signatures(contract) : List.of(),
                contract != null ? contract.getPdfSha256() : null);
    }

    record Acceptance(AcceptanceMethod method, String text, Dispute dispute) {}

    /** Manual / automatic / by dispute, from the journal (the last confirming event wins). */
    Acceptance acceptance(Milestone m, List<MilestoneEvent> events) {
        MilestoneEvent confirming = null;
        for (MilestoneEvent e : events) {
            if (e.getType() == MilestoneEventType.CONFIRMED || e.getType() == MilestoneEventType.AUTO_CONFIRMED) {
                confirming = e;
            }
        }
        Order order = m.getOrder();
        if (confirming != null && confirming.getType() == MilestoneEventType.AUTO_CONFIRMED) {
            return new Acceptance(
                    AcceptanceMethod.AUTO,
                    "Автоматически: этап сдан " + fmt(m.getSubmittedAt()) + ", заказчик не ответил в течение 48 часов,"
                            + " этап принят " + fmt(confirming.getCreatedAt()) + " (п. 3.1 договора)",
                    null);
        }
        if (confirming != null && order.getCustomer().getId().equals(confirming.getActorId())) {
            return new Acceptance(
                    AcceptanceMethod.MANUAL,
                    "Заказчиком в приложении StroyCheck KZ: " + fmt(confirming.getCreatedAt())
                            + ", по каждому критерию приёмки",
                    null);
        }
        Dispute dispute = disputeRepository
                .findFirstByMilestoneIdAndTypeAndStatusOrderByResolvedAtDesc(
                        m.getId(), DisputeType.MILESTONE, DisputeStatus.RESOLVED)
                .orElse(null);
        return new Acceptance(
                AcceptanceMethod.DISPUTE,
                "Решением администратора платформы по спору"
                        + (dispute != null
                                ? " № " + shortId(dispute.getId()) + " от " + fmt(dispute.getResolvedAt())
                                : "")
                        + ". Решение администратора является рекомендацией сторонам и не лишает их права на суд",
                dispute);
    }

    private List<CriterionView> criteria(Milestone m) {
        return m.getCriteria().stream()
                .filter(c -> c.getState() == CriterionState.ACTIVE)
                .sorted(Comparator.comparing(c -> c.getSortOrder() == null ? 0 : c.getSortOrder()))
                .map(c ->
                        new CriterionView(c.getText(), c.isPhotoRequired(), resultLabel(c.getResult()), c.getComment()))
                .toList();
    }

    private List<PhotoView> photos(Milestone m) {
        List<PhotoView> result = new ArrayList<>();
        for (MilestoneMedia media : m.getMedia()) {
            if (media.getMediaType() != MediaType.PHOTO) {
                continue;
            }
            String warning = null;
            if (media.getExifTakenAt() == null) {
                warning = "нет даты съёмки (EXIF)";
            } else if (media.getCreatedAt() != null
                    && media.getExifTakenAt().plus(EXIF_TOLERANCE).isBefore(media.getCreatedAt())) {
                warning = "снято более чем за 24 ч до загрузки";
            }
            result.add(new PhotoView(
                    thumbnail(media.getFileKey()),
                    media.getCriterion() != null ? media.getCriterion().getText() : null,
                    fmt(media.getExifTakenAt()),
                    fmt(media.getCreatedAt()),
                    media.getSha256(),
                    warning));
        }
        return result;
    }

    private List<SignatureView> signatures(Contract contract) {
        UUID customerId = contract.getOrder().getCustomer().getId();
        return smsVerificationRepository
                .findByContractIdAndVerifiedAtIsNotNullOrderByVerifiedAtAsc(contract.getId())
                .stream()
                .filter(v -> Objects.equals(v.getContractRevision(), contract.getRevision()))
                .map(v -> new SignatureView(
                        customerId.equals(v.getUser().getId()) ? "Заказчик" : "Подрядчик",
                        fmt(v.getVerifiedAt()),
                        ContractSigningService.maskPhone(v.getPhone()),
                        v.getDocumentSha256()))
                .toList();
    }

    /** JPEG thumbnail as a data URI; null if the image cannot be read (e.g. WebP). */
    String thumbnail(String key) {
        try {
            byte[] bytes = storageService.downloadBytes(minioConfig.getBuckets().getMedia(), key);
            BufferedImage src = ImageIO.read(new ByteArrayInputStream(bytes));
            if (src == null) {
                return null;
            }
            int width = Math.min(THUMBNAIL_WIDTH, src.getWidth());
            int height = Math.max(1, src.getHeight() * width / src.getWidth());
            BufferedImage dst = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = dst.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, width, height, java.awt.Color.WHITE, null);
            g.dispose();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(dst, "jpg", out);
            return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (Exception e) {
            log.warn("No thumbnail for {}: {}", key, e.getMessage());
            return null;
        }
    }

    // ── Helpers ─────────────────────────────────────────────────

    private void checkAccess(UUID orderId, UUID userId) {
        Order order = orderRepository
                .findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
        orderAccessChecker.checkAccess(order, userId);
    }

    private static int indexOf(List<Milestone> all, Milestone m) {
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).getId().equals(m.getId())) {
                return i;
            }
        }
        return all.size();
    }

    private static String resultLabel(CriterionResult r) {
        if (r == null) return "—";
        return switch (r) {
            case MET -> "выполнен";
            case NOT_MET -> "не выполнен";
            default -> "не проверен";
        };
    }

    static String money(BigDecimal amount) {
        if (amount == null) return "—";
        NumberFormat nf = NumberFormat.getNumberInstance(new Locale("ru", "KZ"));
        nf.setMaximumFractionDigits(2);
        return nf.format(amount) + " ₸";
    }

    static String fmt(OffsetDateTime t) {
        return t == null ? null : t.atZoneSameInstant(ZONE).format(DATE_TIME);
    }

    private static String fmtDate(OffsetDateTime t) {
        return t.atZoneSameInstant(ZONE).format(DATE);
    }

    private static OffsetDateTime latest(OffsetDateTime a, OffsetDateTime b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }

    private static String shortId(UUID id) {
        return id.toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private static String joinNonBlank(String a, String b) {
        if (a == null || a.isBlank()) return b;
        if (b == null || b.isBlank()) return a;
        return a + ", " + b;
    }
}
