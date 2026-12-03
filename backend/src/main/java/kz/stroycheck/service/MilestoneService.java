package kz.stroycheck.service;

import java.io.IOException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.CreateMilestoneRequest;
import kz.stroycheck.dto.CriterionReview;
import kz.stroycheck.dto.DisputeMilestoneRequest;
import kz.stroycheck.dto.MilestoneDto;
import kz.stroycheck.dto.ReviewMilestoneRequest;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ForbiddenException;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.DisputeRepository;
import kz.stroycheck.repository.MilestoneEventRepository;
import kz.stroycheck.repository.MilestoneMediaRepository;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.UserRepository;
import kz.stroycheck.util.PhotoEvidence;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Service for order milestones: creation, submission with photo evidence, acceptance by criteria, rework and
 * disputes (TZ-2).
 * <p>
 * PENDING → SUBMITTED → CONFIRMED. If at least one criterion is NOT_MET the milestone goes to REWORK; the 3rd
 * refusal opens a dispute instead. Every transition is written to the append-only journal.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MilestoneService {

    /** The refusal with this number opens a dispute instead of another rework. */
    static final int REFUSALS_BEFORE_DISPUTE = 3;

    static final long AUTO_CONFIRM_HOURS = 48;

    private static final Set<DisputeStatus> OPEN_DISPUTE =
            EnumSet.of(DisputeStatus.OPEN, DisputeStatus.NEGOTIATING, DisputeStatus.MODERATING);

    private final MilestoneRepository milestoneRepository;
    private final MilestoneMediaRepository milestoneMediaRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final StorageService storageService;
    private final MinioConfig minioConfig;
    private final OrderService orderService;
    private final kz.stroycheck.security.OrderAccessChecker orderAccessChecker;
    private final kz.stroycheck.mapper.MilestoneMapper milestoneMapper;
    private final NotificationService notificationService;
    private final StagePaymentService stagePaymentService;
    private final CriteriaService criteriaService;
    private final MilestoneEventService eventService;
    private final MilestoneEventRepository eventRepository;
    private final DisputeRepository disputeRepository;
    private final ContractGate contractGate;
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final MilestoneSplitPolicy splitPolicy;
    private final MilestoneSplitService splitService;

    private static final int MAX_FILES_PER_REQUEST = 5;
    private static final int MAX_MEDIA_PER_MILESTONE = 10;
    private static final int MAX_MILESTONES_PER_ORDER = 20;

    /**
     * Create multiple milestones for an order.
     */
    @Transactional
    public List<MilestoneDto> createMilestones(UUID orderId, UUID customerId, List<CreateMilestoneRequest> requests) {
        Order order = orderRepository
                .findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));

        if (!order.getCustomer().getId().equals(customerId)) {
            throw new ForbiddenException("Access denied - you are not the owner of this order");
        }

        if (order.getStatus() != OrderStatus.DRAFT
                && order.getStatus() != OrderStatus.PUBLISHED
                && order.getStatus() != OrderStatus.PENDING_BRIGADE) {
            throw new BusinessException(
                    ErrorCode.ORDER_INVALID_STATUS_TRANSITION, "Milestones can only be created for new orders");
        }

        if (requests == null || requests.isEmpty()) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "At least one milestone is required");
        }
        if (order.getStatus() == OrderStatus.PUBLISHED) {
            // The publication conditions (TZ-4, 5.1) must survive replacing the milestones
            List<String> withoutCriteria = requests.stream()
                    .filter(r -> r.criteria() == null || r.criteria().isEmpty())
                    .map(CreateMilestoneRequest::title)
                    .toList();
            if (!withoutCriteria.isEmpty()) {
                throw new BusinessException(
                        ErrorCode.ORDER_NOT_PUBLISHABLE,
                        "Acceptance criteria are missing for milestones: " + String.join(", ", withoutCriteria));
            }
        }
        if (requests.size() > MAX_MILESTONES_PER_ORDER) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR,
                    "Maximum " + MAX_MILESTONES_PER_ORDER + " milestones per order");
        }

        long sum = requests.stream().mapToLong(CreateMilestoneRequest::amount).sum();
        if (sum != order.getTotalAmount()) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR, "Milestone amounts do not match the total order amount");
        }

        List<CreateMilestoneRequest> ordered = requests.stream()
                .sorted(java.util.Comparator.comparing(CreateMilestoneRequest::sortOrder))
                .toList();
        splitPolicy.validate(
                ordered.stream().map(CreateMilestoneRequest::title).toList(),
                ordered.stream().map(CreateMilestoneRequest::amount).toList(),
                order.getTotalAmount());

        // Protection against deleting if any milestone is not PENDING
        boolean hasNonPending = order.getMilestones().stream().anyMatch(m -> m.getStatus() != MilestoneStatus.PENDING);
        if (hasNonPending) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR,
                    "Cannot recreate milestones because some are already submitted or confirmed");
        }
        // The journal is append-only: milestones with records must never be deleted
        if (!order.getMilestones().isEmpty() && eventRepository.existsForOrder(orderId)) {
            throw new BusinessException(ErrorCode.MILESTONE_HAS_EVENTS);
        }

        // Replace the old milestones through orphanRemoval only (media and criteria cascade from Milestone,
        // stage payments go by ON DELETE CASCADE). Deleting them in a batch as well made Hibernate delete the
        // same rows twice on flush: 0 rows affected -> optimistic-lock failure -> 409 on re-saving the split.
        // Flush so the old rows are gone before the new ones are inserted.
        if (!order.getMilestones().isEmpty()) {
            order.getMilestones().clear();
            milestoneRepository.flush();
        }

        List<Milestone> milestones = new ArrayList<>();
        for (CreateMilestoneRequest req : requests) {
            Milestone m = Milestone.builder()
                    .order(order)
                    .title(req.title())
                    .description(req.description())
                    .amount(req.amount())
                    .percentOfTotal(req.percentOfTotal())
                    .sortOrder(req.sortOrder())
                    .dueDate(req.dueDate())
                    .status(MilestoneStatus.PENDING)
                    .build();
            milestones.add(m);
        }

        List<Milestone> saved = milestoneRepository.saveAll(milestones);
        stagePaymentService.createForMilestones(saved);
        for (int i = 0; i < saved.size(); i++) {
            criteriaService.createInitial(saved.get(i), requests.get(i).criteria());
        }
        // The brigade must see and accept exactly these milestones (pending split proposal is superseded)
        splitService.onMilestonesReplaced(order);
        log.info("Created {} milestones for orderId={}", saved.size(), orderId);

        return saved.stream().map(milestoneMapper::toDto).toList();
    }

    /**
     * Get all milestones for an order.
     */
    @Transactional(readOnly = true)
    public List<MilestoneDto> getMilestones(UUID orderId, UUID userId) {
        Order order = orderRepository
                .findByIdWithMilestones(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
        checkAccess(order, userId);

        return order.getMilestones().stream().map(milestoneMapper::toDto).toList();
    }

    /**
     * Get milestone by ID.
     */
    @Transactional(readOnly = true)
    public MilestoneDto getMilestoneById(UUID orderId, UUID milestoneId, UUID userId) {
        Milestone m = findMilestone(orderId, milestoneId, userId);
        return milestoneMapper.toDto(m);
    }

    /**
     * Brigade submits a milestone (first time or after REWORK).
     * Every criterion with photo_required needs at least one photo of the brigade linked to it.
     */
    @Transactional
    public MilestoneDto submitMilestone(UUID orderId, UUID milestoneId, UUID brigadeUserId) {
        Milestone m = findMilestone(orderId, milestoneId, brigadeUserId);
        Order order = m.getOrder();

        if (!order.getBrigade().getId().equals(brigadeUserId)) {
            throw new ForbiddenException("Only assigned brigade can submit the milestone");
        }

        if (m.getStatus() != MilestoneStatus.PENDING && m.getStatus() != MilestoneStatus.REWORK) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR, "Milestone cannot be submitted in its current status");
        }
        contractGate.requireSignedContract(orderId); // TZ-3: no work without a signed contract

        // Ensure all previous milestones are confirmed before this one can be submitted
        List<Milestone> allMilestones = milestoneRepository.findByOrderIdOrderBySortOrderAsc(orderId);
        for (Milestone prev : allMilestones) {
            if (prev.getId().equals(milestoneId)) {
                break; // Reached the current milestone, all previous are confirmed
            }
            if (prev.getStatus() != MilestoneStatus.CONFIRMED) {
                throw new BusinessException(
                        ErrorCode.GENERAL_VALIDATION_ERROR,
                        "Previous milestone '" + prev.getTitle() + "' must be confirmed before submitting this one.");
            }
        }

        requirePhotosForCriteria(m, brigadeUserId);

        boolean resubmission = m.getStatus() == MilestoneStatus.REWORK;
        if (resubmission) {
            // NOT_MET criteria are checked again, MET ones stay accepted
            for (MilestoneCriterion c : activeCriteria(m)) {
                if (c.getResult() == CriterionResult.NOT_MET) {
                    c.setResult(CriterionResult.PENDING);
                }
            }
            m.setReworkDueAt(null);
            m.setReworkOverdueNotifiedAt(null);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        m.setStatus(MilestoneStatus.SUBMITTED);
        m.setSubmittedAt(now);
        m.setAutoConfirmAt(now.plusHours(AUTO_CONFIRM_HOURS)); // restarts on every submission

        m = milestoneRepository.save(m);
        orderService.transitionToInProgress(orderId);
        eventService.record(
                m.getId(),
                brigadeUserId,
                MilestoneEventType.SUBMITTED,
                "round",
                m.getReworkCount() + 1,
                "autoConfirmAt",
                m.getAutoConfirmAt());

        notificationService.send(
                order.getCustomer().getId(),
                NotificationState.MILESTONE,
                resubmission ? "Этап сдан повторно" : "Этап передан на проверку",
                "Бригада сдала этап «" + m.getTitle() + "» по заказу «" + order.getTitle()
                        + "». Проверьте критерии приёмки.",
                "/orders/" + order.getId());

        log.info("Milestone submitted: id={}, resubmission={}", milestoneId, resubmission);
        return milestoneMapper.toDto(m);
    }

    /**
     * Customer checks every pending criterion. All MET → CONFIRMED; any NOT_MET → REWORK
     * (or a dispute on the 3rd refusal).
     */
    @Transactional
    public MilestoneDto reviewMilestone(
            UUID orderId, UUID milestoneId, UUID customerUserId, ReviewMilestoneRequest request) {
        Milestone m = findMilestone(orderId, milestoneId, customerUserId);
        Order order = m.getOrder();
        if (!order.getCustomer().getId().equals(customerUserId)) {
            throw new ForbiddenException("Only the customer can review the milestone");
        }
        if (m.getStatus() != MilestoneStatus.SUBMITTED) {
            throw new BusinessException(
                    ErrorCode.MILESTONE_INVALID_STATUS, "Only a submitted milestone can be reviewed");
        }

        Map<UUID, MilestoneCriterion> pending = activeCriteria(m).stream()
                .filter(c -> c.getResult() == CriterionResult.PENDING)
                .collect(Collectors.toMap(MilestoneCriterion::getId, c -> c));
        Map<UUID, CriterionReview> reviews = new HashMap<>();
        for (CriterionReview r : request.results()) {
            if (!pending.containsKey(r.criterionId()) || reviews.put(r.criterionId(), r) != null) {
                throw new BusinessException(
                        ErrorCode.MILESTONE_REVIEW_INVALID, "Unknown, already accepted or duplicated criterion");
            }
            if (r.result() == CriterionResult.PENDING) {
                throw new BusinessException(ErrorCode.MILESTONE_REVIEW_INVALID, "Result must be MET or NOT_MET");
            }
            if (r.result() == CriterionResult.NOT_MET
                    && (r.comment() == null || r.comment().isBlank())) {
                throw new BusinessException(
                        ErrorCode.MILESTONE_REVIEW_INVALID, "A comment is required for every NOT_MET criterion");
            }
        }
        if (!reviews.keySet().equals(pending.keySet())) {
            throw new BusinessException(ErrorCode.MILESTONE_REVIEW_INVALID, "Every pending criterion must be checked");
        }

        List<MilestoneCriterion> notMet = new ArrayList<>();
        for (CriterionReview r : reviews.values()) {
            MilestoneCriterion c = pending.get(r.criterionId());
            c.setResult(r.result());
            c.setComment(
                    r.comment() != null && !r.comment().isBlank() ? r.comment().trim() : null);
            if (r.result() == CriterionResult.NOT_MET) {
                notMet.add(c);
            }
        }
        eventService.record(
                m.getId(),
                customerUserId,
                MilestoneEventType.REVIEWED,
                "met",
                reviews.size() - notMet.size(),
                "notMet",
                notMet.size(),
                "notMetCriteria",
                notMet.stream().map(c -> c.getId().toString()).collect(Collectors.joining(",")));

        if (notMet.isEmpty()) {
            return milestoneMapper.toDto(confirmInternal(m, customerUserId, MilestoneEventType.CONFIRMED));
        }

        m.setReworkCount(m.getReworkCount() + 1);
        m.setAutoConfirmAt(null);
        String reasons = notMet.stream()
                // The comment is followed by our own "." / "; " — drop the customer's trailing punctuation
                .map(c -> "«" + c.getText() + "»: " + stripTrailingPunctuation(c.getComment()))
                .collect(Collectors.joining("; "));

        if (m.getReworkCount() >= REFUSALS_BEFORE_DISPUTE) {
            openDispute(
                    m,
                    order.getCustomer(),
                    "Автоматически: " + m.getReworkCount() + "-й отказ в приёмке. Не выполнено: " + reasons,
                    notMet);
            notificationService.send(
                    order.getBrigade().getId(),
                    NotificationState.DISPUTE,
                    "Открыт спор по этапу",
                    "Этап «" + m.getTitle() + "» не принят в " + m.getReworkCount()
                            + "-й раз, открыт спор. Администратор свяжется с вами.",
                    "/orders/" + order.getId());
        } else {
            m.setStatus(MilestoneStatus.REWORK);
            milestoneRepository.save(m);
            eventService.record(
                    m.getId(),
                    customerUserId,
                    MilestoneEventType.REWORK_REQUESTED,
                    "refusal",
                    m.getReworkCount(),
                    "reasons",
                    reasons);
            notificationService.send(
                    order.getBrigade().getId(),
                    NotificationState.MILESTONE,
                    "Этап отправлен на доработку",
                    "Заказчик не принял этап «" + m.getTitle() + "». Не выполнено: " + reasons
                            + ". Исправьте и сдайте снова.",
                    "/orders/" + order.getId() + "/milestones/" + m.getId());
        }
        log.info("Milestone {} refused (refusal #{}), status={}", m.getId(), m.getReworkCount(), m.getStatus());
        return milestoneMapper.toDto(m);
    }

    /**
     * Customer accepts the whole milestone at once: all pending criteria become MET.
     */
    @Transactional
    public MilestoneDto confirmMilestone(UUID orderId, UUID milestoneId, UUID customerUserId) {
        Milestone m = findMilestone(orderId, milestoneId, customerUserId);
        Order order = m.getOrder();

        if (!order.getCustomer().getId().equals(customerUserId)) {
            throw new ForbiddenException("Only the customer can accept the milestone");
        }

        if (m.getStatus() != MilestoneStatus.SUBMITTED) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR, "Only a submitted milestone can be accepted");
        }
        markPendingCriteriaMet(m, null);
        return milestoneMapper.toDto(confirmInternal(m, customerUserId, MilestoneEventType.CONFIRMED));
    }

    /**
     * Auto-acceptance 48 hours after submission without the customer's answer (scheduler).
     * Returns false if the milestone is no longer eligible.
     */
    @Transactional
    public boolean autoConfirmMilestone(UUID milestoneId) {
        Milestone m = milestoneRepository.findById(milestoneId).orElse(null);
        OffsetDateTime now = OffsetDateTime.now(clock);
        if (m == null
                || m.getStatus() != MilestoneStatus.SUBMITTED
                || m.getAutoConfirmAt() == null
                || m.getAutoConfirmAt().isAfter(now)) {
            return false;
        }
        markPendingCriteriaMet(m, "Автоприёмка: заказчик не ответил " + AUTO_CONFIRM_HOURS + " ч");
        confirmInternal(m, null, MilestoneEventType.AUTO_CONFIRMED);
        return true;
    }

    /**
     * Opens a MILESTONE dispute: the customer from SUBMITTED, the brigade from REWORK.
     */
    @Transactional
    public MilestoneDto disputeMilestone(UUID orderId, UUID milestoneId, UUID userId, DisputeMilestoneRequest request) {
        Milestone m = findMilestone(orderId, milestoneId, userId);
        Order order = m.getOrder();
        boolean isCustomer = order.getCustomer().getId().equals(userId);
        boolean isBrigade =
                order.getBrigade() != null && order.getBrigade().getId().equals(userId);

        if (isCustomer && m.getStatus() != MilestoneStatus.SUBMITTED) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR, "A dispute can only be opened for a submitted milestone");
        }
        if (isBrigade && m.getStatus() != MilestoneStatus.REWORK) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR,
                    "The brigade can open a dispute only for a milestone in rework");
        }
        if (!isCustomer && !isBrigade) {
            throw new ForbiddenException("Only the parties of the order can open a dispute");
        }

        Set<UUID> ids = request.criterionIds() != null ? new HashSet<>(request.criterionIds()) : Set.of();
        List<MilestoneCriterion> disputed =
                activeCriteria(m).stream().filter(c -> ids.contains(c.getId())).toList();
        if (disputed.size() != ids.size()) {
            throw new ResourceNotFoundException(ErrorCode.CRITERION_NOT_FOUND);
        }

        User raisedBy = userRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));
        m.setDisputeReason(request.description());
        m.setAutoConfirmAt(null);
        openDispute(m, raisedBy, request.description(), disputed);

        UUID other =
                isCustomer ? order.getBrigade().getId() : order.getCustomer().getId();
        notificationService.send(
                other,
                NotificationState.DISPUTE,
                "Открыт спор по этапу",
                (isCustomer ? "Заказчик" : "Бригада") + " открыл(а) спор по этапу «" + m.getTitle() + "». Причина: "
                        + request.description() + ". Администратор свяжется с вами.",
                "/orders/" + order.getId());

        log.info("Milestone disputed: id={} by {}", milestoneId, isCustomer ? "customer" : "brigade");
        return milestoneMapper.toDto(m);
    }

    // ── Dispute decisions (called by DisputeService) ─────────────────────

    /** ACCEPTED / PARTIAL: DISPUTED → CONFIRMED. */
    @Transactional
    public void acceptAfterDispute(Milestone m, UUID adminId) {
        requireDisputed(m);
        confirmInternal(m, adminId, MilestoneEventType.CONFIRMED);
    }

    /** REWORK_REQUIRED: DISPUTED → REWORK with a deadline. */
    @Transactional
    public void requireReworkAfterDispute(Milestone m, OffsetDateTime dueAt, UUID adminId) {
        requireDisputed(m);
        m.setStatus(MilestoneStatus.REWORK);
        m.setReworkDueAt(dueAt);
        m.setReworkOverdueNotifiedAt(null);
        milestoneRepository.save(m);
        restoreOrderAfterDispute(m.getOrder());
        eventService.record(m.getId(), adminId, MilestoneEventType.REWORK_REQUESTED, "dueAt", dueAt, "byAdmin", true);
    }

    /** Notifies the parties and admins once that the REWORK deadline passed. */
    @Transactional
    public boolean notifyReworkOverdue(UUID milestoneId) {
        Milestone m = milestoneRepository.findById(milestoneId).orElse(null);
        OffsetDateTime now = OffsetDateTime.now(clock);
        if (m == null
                || m.getStatus() != MilestoneStatus.REWORK
                || m.getReworkDueAt() == null
                || m.getReworkDueAt().isAfter(now)
                || m.getReworkOverdueNotifiedAt() != null) {
            return false;
        }
        m.setReworkOverdueNotifiedAt(now);
        milestoneRepository.save(m);
        eventService.record(m.getId(), null, MilestoneEventType.REWORK_OVERDUE, "dueAt", m.getReworkDueAt());

        Order order = m.getOrder();
        String text = "Срок доработки этапа «" + m.getTitle() + "» по заказу «" + order.getTitle() + "» истёк.";
        String link = "/orders/" + order.getId() + "/milestones/" + m.getId();
        notificationService.send(
                order.getCustomer().getId(), NotificationState.MILESTONE, "Срок доработки истёк", text, link);
        notificationService.send(
                order.getBrigade().getId(), NotificationState.MILESTONE, "Срок доработки истёк", text, link);
        for (User admin : userRepository.findByRole(UserRole.ADMIN)) {
            notificationService.send(admin.getId(), NotificationState.DISPUTE, "Срок доработки истёк", text, link);
        }
        return true;
    }

    /**
     * Upload photos for a milestone.
     * <ul>
     *   <li>Brigade: in PENDING or REWORK, optionally linked to a criterion (needed for photo_required).</li>
     *   <li>Customer: in SUBMITTED, as evidence for NOT_MET criteria.</li>
     * </ul>
     * The server stores its own upload time, the EXIF capture date and the SHA-256 of every file.
     */
    @Transactional
    public MilestoneDto uploadMedia(UUID orderId, UUID milestoneId, UUID userId, List<MultipartFile> files) {
        return uploadMedia(orderId, milestoneId, userId, files, null);
    }

    @Transactional
    public MilestoneDto uploadMedia(
            UUID orderId, UUID milestoneId, UUID userId, List<MultipartFile> files, UUID criterionId) {
        Milestone m = findMilestone(orderId, milestoneId, userId);
        User u = userRepository
                .findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));

        Order order = m.getOrder();
        boolean isBrigade =
                order.getBrigade() != null && order.getBrigade().getId().equals(userId);
        boolean isCustomer = order.getCustomer().getId().equals(userId);

        if (isBrigade) {
            if (m.getStatus() != MilestoneStatus.PENDING && m.getStatus() != MilestoneStatus.REWORK) {
                throw new BusinessException(
                        ErrorCode.GENERAL_VALIDATION_ERROR,
                        "Media can only be uploaded for milestones in PENDING or REWORK status");
            }
        } else if (isCustomer) {
            if (m.getStatus() != MilestoneStatus.SUBMITTED) {
                throw new BusinessException(
                        ErrorCode.GENERAL_VALIDATION_ERROR,
                        "The customer can attach photos only while checking a submitted milestone");
            }
        } else {
            throw new ForbiddenException("Only the parties of the order can upload media");
        }

        MilestoneCriterion criterion = null;
        if (criterionId != null) {
            criterion = activeCriteria(m).stream()
                    .filter(c -> c.getId().equals(criterionId))
                    .findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.CRITERION_NOT_FOUND));
        }

        // Per-request limit
        if (files == null || files.isEmpty()) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "At least one file is required");
        }
        if (files.size() > MAX_FILES_PER_REQUEST) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR, "Maximum " + MAX_FILES_PER_REQUEST + " files per request");
        }

        // Total media limit per milestone
        int currentMediaCount = m.getMedia().size();
        if (currentMediaCount + files.size() > MAX_MEDIA_PER_MILESTONE) {
            throw new BusinessException(
                    ErrorCode.GENERAL_VALIDATION_ERROR,
                    "Maximum " + MAX_MEDIA_PER_MILESTONE + " media files per milestone (currently: " + currentMediaCount
                            + ")");
        }

        String mediaBucket = minioConfig.getBuckets().getMedia();

        for (MultipartFile file : files) {
            String cType = file.getContentType();
            if (cType == null || !cType.startsWith("image/")) {
                throw new BusinessException(
                        ErrorCode.GENERAL_VALIDATION_ERROR, "Only photo uploads are allowed for milestones");
            }

            byte[] bytes;
            try {
                bytes = file.getBytes();
            } catch (IOException e) {
                throw new BusinessException(ErrorCode.STORAGE_UPLOAD_FAILED, "Cannot read the uploaded file");
            }
            String sha256 = PhotoEvidence.sha256(bytes);
            OffsetDateTime exifTakenAt = PhotoEvidence.exifTakenAt(bytes).orElse(null);

            String key = storageService.upload(mediaBucket, file, "milestones");
            String url = storageService.getPublicUrl(mediaBucket, key);

            MilestoneMedia mm = MilestoneMedia.builder()
                    .milestone(m)
                    .uploadedBy(u)
                    .fileKey(key)
                    .fileUrl(url)
                    .mediaType(MediaType.PHOTO)
                    .fileSizeBytes(file.getSize())
                    .criterion(criterion)
                    .sha256(sha256)
                    .exifTakenAt(exifTakenAt)
                    .createdAt(OffsetDateTime.now(clock))
                    .build();
            mm = milestoneMediaRepository.save(mm);
            m.getMedia().add(mm);
            eventService.record(
                    m.getId(),
                    userId,
                    MilestoneEventType.MEDIA_UPLOADED,
                    "mediaId",
                    mm.getId(),
                    "sha256",
                    sha256,
                    "criterionId",
                    criterion != null ? criterion.getId() : null,
                    "exifTakenAt",
                    exifTakenAt);
        }

        log.info("Uploaded {} photos for milestone: id={}", files.size(), milestoneId);
        return milestoneMapper.toDto(m);
    }

    // ── Private helpers ──────────────────────────────────────────

    /** DISPUTED/SUBMITTED → CONFIRMED: stage payment becomes DUE, order may become COMPLETED. */
    private Milestone confirmInternal(Milestone m, UUID actorId, MilestoneEventType eventType) {
        Order order = m.getOrder();
        m.setStatus(MilestoneStatus.CONFIRMED);
        m.setConfirmedAt(OffsetDateTime.now(clock));
        m.setAutoConfirmAt(null);
        m.setReworkDueAt(null);
        m = milestoneRepository.save(m);
        eventService.record(m.getId(), actorId, eventType);

        log.info("Milestone confirmed: id={}, by={}", m.getId(), eventType);

        // Single hook for manual, 48h auto and admin confirmation: the stage payment becomes DUE.
        stagePaymentService.onMilestoneConfirmed(m);
        // TZ-3: the act of completed work is generated after commit (Kafka)
        eventPublisher.publishEvent(new kz.stroycheck.kafka.event.MilestoneActEvent(m.getId()));
        restoreOrderAfterDispute(order);
        orderService.checkAndCompleteOrder(order.getId());

        notificationService.send(
                order.getBrigade().getId(),
                NotificationState.MILESTONE,
                "Этап подтверждён",
                "Этап «" + m.getTitle() + "» принят. Ожидайте оплату от заказчика.",
                "/orders/" + order.getId());
        return m;
    }

    private void openDispute(Milestone m, User raisedBy, String description, List<MilestoneCriterion> criteria) {
        if (disputeRepository.existsByMilestoneIdAndStatusIn(m.getId(), OPEN_DISPUTE)) {
            throw new BusinessException(ErrorCode.DISPUTE_ALREADY_EXISTS);
        }
        Dispute d = disputeRepository.save(Dispute.builder()
                .order(m.getOrder())
                .milestone(m)
                .raisedBy(raisedBy)
                .type(DisputeType.MILESTONE)
                .description(description)
                .criteria(new HashSet<>(criteria))
                .build());

        m.setStatus(MilestoneStatus.DISPUTED);
        milestoneRepository.save(m);
        Order order = m.getOrder();
        order.setStatus(OrderStatus.DISPUTED);
        orderRepository.save(order);
        eventService.record(
                m.getId(),
                raisedBy.getId(),
                MilestoneEventType.DISPUTE_OPENED,
                "disputeId",
                d.getId(),
                "criteria",
                criteria.stream().map(c -> c.getId().toString()).collect(Collectors.joining(",")));
    }

    /** The order leaves DISPUTED when none of its milestones is disputed any more. */
    private void restoreOrderAfterDispute(Order order) {
        if (order.getStatus() != OrderStatus.DISPUTED) {
            return;
        }
        boolean stillDisputed =
                milestoneRepository.countByOrderIdAndStatus(order.getId(), MilestoneStatus.DISPUTED) > 0;
        if (!stillDisputed) {
            order.setStatus(OrderStatus.IN_PROGRESS);
            orderRepository.save(order);
        }
    }

    private void requirePhotosForCriteria(Milestone m, UUID brigadeUserId) {
        for (MilestoneCriterion c : activeCriteria(m)) {
            if (!c.isPhotoRequired() || c.getResult() == CriterionResult.MET) {
                continue;
            }
            boolean hasPhoto = m.getMedia().stream()
                    .anyMatch(mm -> mm.getCriterion() != null
                            && mm.getCriterion().getId().equals(c.getId())
                            && mm.getUploadedBy() != null
                            && mm.getUploadedBy().getId().equals(brigadeUserId));
            if (!hasPhoto) {
                throw new BusinessException(
                        ErrorCode.CRITERIA_PHOTO_REQUIRED,
                        "A photo is required for the criterion «" + c.getText() + "»");
            }
        }
    }

    private static void markPendingCriteriaMet(Milestone m, String comment) {
        for (MilestoneCriterion c : activeCriteria(m)) {
            if (c.getResult() == CriterionResult.PENDING) {
                c.setResult(CriterionResult.MET);
                if (comment != null) {
                    c.setComment(comment);
                }
            }
        }
    }

    private static List<MilestoneCriterion> activeCriteria(Milestone m) {
        return m.getCriteria().stream()
                .filter(c -> c.getState() == CriterionState.ACTIVE)
                .toList();
    }

    private static void requireDisputed(Milestone m) {
        if (m.getStatus() != MilestoneStatus.DISPUTED) {
            throw new BusinessException(ErrorCode.MILESTONE_INVALID_STATUS, "The milestone is not disputed");
        }
    }

    private Milestone findMilestone(UUID orderId, UUID milestoneId, UUID userId) {
        Milestone m = milestoneRepository
                .findById(milestoneId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.GENERAL_NOT_FOUND, "Milestone not found"));

        if (!m.getOrder().getId().equals(orderId)) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "Milestone does not belong to this order");
        }

        checkAccess(m.getOrder(), userId);
        return m;
    }

    private void checkAccess(Order order, UUID userId) {
        orderAccessChecker.checkAccess(order, userId);
    }

    private static String stripTrailingPunctuation(String text) {
        return text == null ? "" : text.strip().replaceAll("[.!?…\\s]+$", "");
    }
}
