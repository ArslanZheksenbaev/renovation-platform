package kz.stroycheck.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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
import kz.stroycheck.util.PageUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Direct stage payments: the customer pays the brigade directly, the platform records the facts.
 * <p>
 * NOT_DUE → DUE (milestone confirmed) → MARKED_PAID (customer: "Paid") → CONFIRMED (brigade: "Received",
 * auto-confirmation after silence, or admin decision); MARKED_PAID → DISPUTED (brigade: "Not received").
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StagePaymentService {

    static final int RECEIPT_URL_TTL_SECONDS = 15 * 60;
    static final long MAX_RECEIPT_SIZE = 10L * 1024 * 1024;
    static final Set<String> RECEIPT_TYPES = Set.of("image/jpeg", "image/png", "application/pdf");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM");

    private final StagePaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final BrigadeRepository brigadeRepository;
    private final DisputeRepository disputeRepository;
    private final UserRepository userRepository;
    private final OrderService orderService;
    private final OrderAccessChecker orderAccessChecker;
    private final NotificationService notificationService;
    private final StorageService storageService;
    private final MinioConfig minioConfig;
    private final PaymentProperties properties;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final MilestoneEventService journal;

    // ── Lifecycle hooks (called from MilestoneService) ────────────────────

    /** Creates NOT_DUE payment records for freshly created milestones. */
    @Transactional
    public void createForMilestones(List<Milestone> milestones) {
        List<StagePayment> payments = milestones.stream()
                .map(m -> StagePayment.builder()
                        .milestone(m)
                        .amount(BigDecimal.valueOf(m.getAmount()))
                        .status(StagePaymentStatus.NOT_DUE)
                        .build())
                .toList();
        paymentRepository.saveAll(payments);
    }

    /**
     * NOT_DUE → DUE. Called in the same transaction as milestone confirmation (manual, auto after 48h or
     * admin decision — all go through {@code MilestoneService.confirmMilestone}).
     */
    @Transactional
    public void onMilestoneConfirmed(Milestone milestone) {
        StagePayment p = paymentRepository.findByMilestoneId(milestone.getId()).orElseGet(() -> StagePayment.builder()
                .milestone(milestone)
                .amount(BigDecimal.valueOf(milestone.getAmount()))
                .status(StagePaymentStatus.NOT_DUE)
                .build());

        if (p.getStatus() != StagePaymentStatus.NOT_DUE) {
            log.warn(
                    "Payment for milestone {} is already {}, skipping DUE transition",
                    milestone.getId(),
                    p.getStatus());
            return;
        }

        p.setStatus(StagePaymentStatus.DUE);
        p.setDueAt(now());
        p = paymentRepository.save(p);

        Order order = milestone.getOrder();
        notificationService.send(
                order.getCustomer().getId(),
                NotificationState.PAYMENT,
                "Этап принят — оплатите бригаде",
                "Оплатите " + formatAmount(p.getAmount()) + " ₸ за этап «" + milestone.getTitle()
                        + "» напрямую бригаде и нажмите «Оплатил».",
                link(order));
        publish(PaymentEvent.DUE, p, false);
        journal.record(milestone.getId(), null, MilestoneEventType.PAYMENT_DUE, "amount", p.getAmount());
        log.info("Payment DUE: paymentId={}, milestoneId={}", p.getId(), milestone.getId());
    }

    // ── Queries ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public OrderPaymentsDto getOrderPayments(UUID orderId, UUID userId) {
        Order order = orderRepository
                .findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
        orderAccessChecker.checkAccess(order, userId);

        boolean isCustomer = order.getCustomer().getId().equals(userId);
        BrigadeRequisitesDto requisites = isCustomer ? loadRequisites(order) : null;

        List<StagePayment> payments = paymentRepository.findByOrderId(orderId);
        List<StagePaymentDto> items = payments.stream()
                .map(p -> toDto(p, isCustomer && p.getStatus() == StagePaymentStatus.DUE ? requisites : null))
                .toList();

        BigDecimal paid = payments.stream()
                .filter(p -> p.getStatus() == StagePaymentStatus.CONFIRMED)
                .map(StagePayment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal total = payments.stream().map(StagePayment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        long accepted = payments.stream()
                .filter(p -> p.getStatus() != StagePaymentStatus.NOT_DUE)
                .count();

        return new OrderPaymentsDto(items, paid, total, accepted, payments.size());
    }

    @Transactional(readOnly = true)
    public PageResponse<StagePaymentDto> getMyPayments(UUID userId, int page, int size) {
        Page<StagePayment> result = paymentRepository.findForUser(
                userId, PageUtils.createPageRequest(page, size, Sort.by(Sort.Direction.DESC, "updatedAt")));
        List<StagePaymentDto> items =
                result.getContent().stream().map(p -> toDto(p, null)).toList();
        return PageResponse.of(items, result.getTotalElements(), page, size);
    }

    /** Presigned URL of the receipt (valid for a short time). Parties of the order and admin only. */
    @Transactional(readOnly = true)
    public String getReceiptUrl(UUID orderId, UUID milestoneId, UUID userId) {
        StagePayment p = findPayment(orderId, milestoneId);
        orderAccessChecker.checkAccess(p.getMilestone().getOrder(), userId);
        if (p.getReceiptKey() == null) {
            throw new ResourceNotFoundException(ErrorCode.PAYMENT_RECEIPT_NOT_FOUND);
        }
        return storageService.getPresignedUrl(
                minioConfig.getBuckets().getDocuments(), p.getReceiptKey(), RECEIPT_URL_TTL_SECONDS);
    }

    /** Sum of unpaid (DUE / MARKED_PAID / DISPUTED) payments of milestones before the given one. */
    @Transactional(readOnly = true)
    public BigDecimal getUnpaidBefore(UUID orderId, Integer sortOrder) {
        return paymentRepository.sumUnpaidBefore(
                orderId,
                sortOrder,
                List.of(StagePaymentStatus.DUE, StagePaymentStatus.MARKED_PAID, StagePaymentStatus.DISPUTED));
    }

    // ── Customer: "Paid" ─────────────────────────────────────────────────

    @Transactional
    public StagePaymentDto markPaid(
            UUID orderId, UUID milestoneId, UUID customerId, PaymentMethod method, MultipartFile receipt) {
        StagePayment p = findPayment(orderId, milestoneId);
        Order order = p.getMilestone().getOrder();
        orderAccessChecker.checkAccess(order, customerId);
        if (!order.getCustomer().getId().equals(customerId)) {
            throw new ForbiddenException("Only the customer can mark the payment as paid");
        }
        if (method == null) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "Payment method is required");
        }
        // Наличные временно отключены: CASH остаётся в enum только для исторических оплат
        if (method == PaymentMethod.CASH) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "Оплата наличными временно недоступна");
        }
        requireStatus(p, StagePaymentStatus.DUE);

        if (receipt != null && !receipt.isEmpty()) {
            validateReceipt(receipt);
            String folder = "receipts/" + orderId + "/" + milestoneId;
            p.setReceiptKey(storageService.upload(minioConfig.getBuckets().getDocuments(), receipt, folder));
        }

        OffsetDateTime now = now();
        p.setMethod(method);
        p.setStatus(StagePaymentStatus.MARKED_PAID);
        p.setMarkedPaidAt(now);
        p.setAutoConfirmAt(now.plus(properties.getAutoConfirm().getAfter()));
        p.setAutoConfirmWarnedAt(null);
        p.setLastRemindedAt(null);
        p = paymentRepository.save(p);

        notificationService.send(
                order.getBrigade().getId(),
                NotificationState.PAYMENT,
                "Заказчик отметил оплату",
                "Заказчик отметил оплату " + formatAmount(p.getAmount()) + " ₸ за этап «"
                        + p.getMilestone().getTitle() + "». Подтвердите получение.",
                link(order));
        publish(PaymentEvent.MARKED_PAID, p, false);
        journal.record(
                milestoneId,
                customerId,
                MilestoneEventType.PAYMENT_MARKED_PAID,
                "method",
                method,
                "hasReceipt",
                p.getReceiptKey() != null);
        log.info("Payment MARKED_PAID: paymentId={}, method={}", p.getId(), method);
        return toDto(p, null);
    }

    // ── Brigade: "Received" ───────────────────────────────────────────────

    @Transactional
    public StagePaymentDto confirm(UUID orderId, UUID milestoneId, UUID brigadeUserId) {
        StagePayment p = findPayment(orderId, milestoneId);
        Order order = p.getMilestone().getOrder();
        orderAccessChecker.checkAccess(order, brigadeUserId);
        requireBrigade(order, brigadeUserId, "Only the brigade can confirm receipt");
        requireStatus(p, StagePaymentStatus.MARKED_PAID);

        doConfirm(p, PaymentConfirmedBy.BRIGADE, brigadeUserId);
        notificationService.send(
                order.getCustomer().getId(),
                NotificationState.PAYMENT,
                "Бригада подтвердила оплату",
                "Бригада подтвердила получение " + formatAmount(p.getAmount()) + " ₸ за этап «"
                        + p.getMilestone().getTitle() + "».",
                link(order));
        return toDto(p, null);
    }

    // ── Brigade: "Not received" ───────────────────────────────────────────

    @Transactional
    public StagePaymentDto dispute(UUID orderId, UUID milestoneId, UUID brigadeUserId, String reason) {
        StagePayment p = findPayment(orderId, milestoneId);
        Order order = p.getMilestone().getOrder();
        orderAccessChecker.checkAccess(order, brigadeUserId);
        requireBrigade(order, brigadeUserId, "Only the brigade can dispute the payment");
        requireStatus(p, StagePaymentStatus.MARKED_PAID);

        p.setStatus(StagePaymentStatus.DISPUTED);
        p.setAutoConfirmAt(null);
        p = paymentRepository.save(p);

        User brigade = userRepository
                .findById(brigadeUserId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));
        disputeRepository.save(Dispute.builder()
                .order(order)
                .milestone(p.getMilestone())
                .raisedBy(brigade)
                .type(DisputeType.PAYMENT)
                .description(reason)
                .build());

        notificationService.send(
                order.getCustomer().getId(),
                NotificationState.DISPUTE,
                "Бригада не получила оплату",
                "Бригада сообщает, что не получила оплату за этап «"
                        + p.getMilestone().getTitle() + "». Причина: " + reason + ". Администратор свяжется с вами.",
                link(order));
        publish(PaymentEvent.DISPUTED, p, false);
        journal.record(milestoneId, brigadeUserId, MilestoneEventType.PAYMENT_DISPUTED, "reason", reason);
        log.info("Payment DISPUTED: paymentId={}", p.getId());
        return toDto(p, null);
    }

    // ── Admin decision on a PAYMENT dispute ───────────────────────────────

    /**
     * DISPUTED → CONFIRMED (money received) or DISPUTED → DUE (no payment; the next "Paid" restarts the
     * auto-confirmation countdown).
     */
    @Transactional
    public void resolveDispute(UUID milestoneId, boolean paymentReceived) {
        resolveDispute(milestoneId, paymentReceived, null);
    }

    @Transactional
    public void resolveDispute(UUID milestoneId, boolean paymentReceived, UUID adminId) {
        StagePayment p = paymentRepository
                .findByMilestoneId(milestoneId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND));
        requireStatus(p, StagePaymentStatus.DISPUTED);
        Order order = p.getMilestone().getOrder();

        if (paymentReceived) {
            doConfirm(p, PaymentConfirmedBy.ADMIN, adminId);
        } else {
            p.setStatus(StagePaymentStatus.DUE);
            p.setMethod(null);
            p.setMarkedPaidAt(null);
            p.setAutoConfirmAt(null);
            p.setAutoConfirmWarnedAt(null);
            p.setLastRemindedAt(null);
            p.setDueAt(now());
            paymentRepository.save(p);
            publish(PaymentEvent.DUE, p, false);
            journal.record(milestoneId, adminId, MilestoneEventType.PAYMENT_DUE, "reason", "dispute: not received");
        }

        // Both parties are notified by DisputeService together with the admin's justification.
        log.info("Payment dispute resolved for order {}: paymentReceived={}", order.getId(), paymentReceived);
    }

    /**
     * PARTIAL dispute decision: lowers the stage payment amount. The new amount must be greater than zero and
     * less than the current one; allowed before the payment is marked as paid.
     */
    @Transactional
    public void changeAmount(UUID milestoneId, BigDecimal newAmount, UUID adminId) {
        StagePayment p = paymentRepository
                .findByMilestoneId(milestoneId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND));
        if (p.getStatus() != StagePaymentStatus.NOT_DUE && p.getStatus() != StagePaymentStatus.DUE) {
            throw new BusinessException(ErrorCode.PAYMENT_INVALID_STATE, "The payment amount can no longer be changed");
        }
        if (newAmount == null || newAmount.signum() <= 0 || newAmount.compareTo(p.getAmount()) >= 0) {
            throw new BusinessException(
                    ErrorCode.DISPUTE_OUTCOME_INVALID,
                    "PARTIAL amount must be greater than 0 and less than " + p.getAmount());
        }
        BigDecimal old = p.getAmount();
        p.setAmount(newAmount);
        paymentRepository.save(p);
        journal.record(milestoneId, adminId, MilestoneEventType.PAYMENT_AMOUNT_CHANGED, "from", old, "to", newAmount);
        log.info("Payment amount changed by dispute decision: milestoneId={}, {} -> {}", milestoneId, old, newAmount);
    }

    // ── Scheduler operations (one transaction per payment) ───────────────

    /** Sends the "auto-confirm in N hours" warning to the brigade. Returns false if nothing was done. */
    @Transactional
    public boolean warnAutoConfirm(UUID paymentId) {
        StagePayment p = paymentRepository.findById(paymentId).orElse(null);
        if (p == null || p.getStatus() != StagePaymentStatus.MARKED_PAID || p.getAutoConfirmWarnedAt() != null) {
            return false;
        }
        OffsetDateTime now = now();
        p.setAutoConfirmWarnedAt(now);
        // If the warning is late, the brigade still gets the full warn-before window.
        OffsetDateTime earliest = now.plus(properties.getAutoConfirm().getWarnBefore());
        if (p.getAutoConfirmAt() == null || p.getAutoConfirmAt().isBefore(earliest)) {
            p.setAutoConfirmAt(earliest);
        }
        paymentRepository.save(p);

        Order order = p.getMilestone().getOrder();
        long hours = properties.getAutoConfirm().getWarnBefore().toHours();
        notificationService.send(
                order.getBrigade().getId(),
                NotificationState.PAYMENT,
                "Оплата скоро будет подтверждена автоматически",
                "Через " + hours + " ч оплата " + formatAmount(p.getAmount()) + " ₸ по этапу «"
                        + p.getMilestone().getTitle()
                        + "» будет считаться полученной. Если денег нет, нажмите «Не получили».",
                link(order));
        log.info("Auto-confirm warning sent: paymentId={}, autoConfirmAt={}", paymentId, p.getAutoConfirmAt());
        return true;
    }

    /** MARKED_PAID → CONFIRMED after silence. Returns false if the payment is no longer eligible. */
    @Transactional
    public boolean autoConfirm(UUID paymentId) {
        StagePayment p = paymentRepository.findById(paymentId).orElse(null);
        OffsetDateTime now = now();
        if (p == null
                || p.getStatus() != StagePaymentStatus.MARKED_PAID
                || p.getAutoConfirmWarnedAt() == null
                || p.getAutoConfirmAt() == null
                || p.getAutoConfirmAt().isAfter(now)) {
            return false;
        }

        doConfirm(p, PaymentConfirmedBy.AUTO, null);

        Order order = p.getMilestone().getOrder();
        long days = properties.getAutoConfirm().getAfter().toDays();
        notificationService.send(
                order.getBrigade().getId(),
                NotificationState.PAYMENT,
                "Оплата подтверждена автоматически",
                "Оплата " + formatAmount(p.getAmount()) + " ₸ по этапу «"
                        + p.getMilestone().getTitle() + "» подтверждена автоматически: вы не ответили " + days + " дн.",
                link(order));
        notificationService.send(
                order.getCustomer().getId(),
                NotificationState.PAYMENT,
                "Оплата принята",
                "Оплата по этапу «" + p.getMilestone().getTitle() + "» принята.",
                link(order));
        log.info("Payment auto-confirmed: paymentId={}", paymentId);
        return true;
    }

    /** Reminder: to the customer for DUE, to the brigade for MARKED_PAID. */
    @Transactional
    public boolean remind(UUID paymentId) {
        StagePayment p = paymentRepository.findById(paymentId).orElse(null);
        if (p == null || (p.getStatus() != StagePaymentStatus.DUE && p.getStatus() != StagePaymentStatus.MARKED_PAID)) {
            return false;
        }
        p.setLastRemindedAt(now());
        paymentRepository.save(p);

        Order order = p.getMilestone().getOrder();
        String title = p.getMilestone().getTitle();
        if (p.getStatus() == StagePaymentStatus.DUE) {
            notificationService.send(
                    order.getCustomer().getId(),
                    NotificationState.PAYMENT,
                    "Напоминание об оплате",
                    "Этап «" + title + "» принят, но оплата " + formatAmount(p.getAmount())
                            + " ₸ ещё не отмечена. Оплатите бригаде и нажмите «Оплатил».",
                    link(order));
        } else {
            notificationService.send(
                    order.getBrigade().getId(),
                    NotificationState.PAYMENT,
                    "Подтвердите получение оплаты",
                    "Заказчик отметил оплату " + formatAmount(p.getAmount()) + " ₸ за этап «" + title
                            + "». Подтвердите получение или нажмите «Не получили»."
                            + autoConfirmHint(p),
                    link(order));
        }
        return true;
    }

    // ── Requisites ────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public BrigadeRequisitesDto getMyRequisites(UUID brigadeUserId) {
        BrigadeProfile bp = brigadeRepository
                .findByUserId(brigadeUserId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BRIGADE_NOT_FOUND));
        return new BrigadeRequisitesDto(bp.getKaspiPhone(), bp.getIban());
    }

    @Transactional
    public BrigadeRequisitesDto updateMyRequisites(UUID brigadeUserId, BrigadeRequisitesDto request) {
        BrigadeProfile bp = brigadeRepository
                .findByUserId(brigadeUserId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.BRIGADE_NOT_FOUND));
        bp.setKaspiPhone(blankToNull(request.kaspiPhone()));
        bp.setIban(blankToNull(request.iban()));
        brigadeRepository.save(bp);
        return new BrigadeRequisitesDto(bp.getKaspiPhone(), bp.getIban());
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    private void doConfirm(StagePayment p, PaymentConfirmedBy by, UUID actorId) {
        p.setStatus(StagePaymentStatus.CONFIRMED);
        p.setConfirmedAt(now());
        p.setConfirmedBy(by);
        p.setAutoConfirmAt(null);
        paymentRepository.saveAndFlush(p);

        Order order = p.getMilestone().getOrder();
        if (order.getBrigade() != null) {
            brigadeRepository.findByUserId(order.getBrigade().getId()).ifPresent(bp -> {
                long earned = bp.getTotalEarned() != null ? bp.getTotalEarned() : 0L;
                bp.setTotalEarned(earned + p.getAmount().longValue());
                brigadeRepository.save(bp);
            });
        }

        publish(PaymentEvent.CONFIRMED, p, by == PaymentConfirmedBy.AUTO);
        journal.record(
                p.getMilestone().getId(),
                actorId,
                MilestoneEventType.PAYMENT_CONFIRMED,
                "by",
                by,
                "amount",
                p.getAmount());
        orderService.checkAndCompleteOrder(order.getId());
        log.info("Payment CONFIRMED: paymentId={}, by={}", p.getId(), by);
    }

    private StagePayment findPayment(UUID orderId, UUID milestoneId) {
        StagePayment p = paymentRepository
                .findByMilestoneId(milestoneId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PAYMENT_NOT_FOUND));
        if (!p.getMilestone().getOrder().getId().equals(orderId)) {
            throw new BusinessException(ErrorCode.GENERAL_VALIDATION_ERROR, "Milestone does not belong to this order");
        }
        return p;
    }

    private void requireStatus(StagePayment p, StagePaymentStatus expected) {
        if (p.getStatus() != expected) {
            throw new BusinessException(
                    ErrorCode.PAYMENT_INVALID_STATE,
                    "Payment must be " + expected + " for this action, but is " + p.getStatus());
        }
    }

    private void requireBrigade(Order order, UUID userId, String message) {
        if (order.getBrigade() == null || !order.getBrigade().getId().equals(userId)) {
            throw new ForbiddenException(message);
        }
    }

    private void validateReceipt(MultipartFile receipt) {
        String type = receipt.getContentType();
        if (type == null || !RECEIPT_TYPES.contains(type) || receipt.getSize() > MAX_RECEIPT_SIZE) {
            throw new BusinessException(ErrorCode.PAYMENT_RECEIPT_INVALID);
        }
    }

    private BrigadeRequisitesDto loadRequisites(Order order) {
        if (order.getBrigade() == null) {
            return null;
        }
        return brigadeRepository
                .findByUserId(order.getBrigade().getId())
                .map(bp -> new BrigadeRequisitesDto(bp.getKaspiPhone(), bp.getIban()))
                .orElse(null);
    }

    StagePaymentDto toDto(StagePayment p, BrigadeRequisitesDto requisites) {
        Milestone m = p.getMilestone();
        return new StagePaymentDto(
                p.getId(),
                m.getOrder().getId(),
                m.getId(),
                m.getTitle(),
                m.getSortOrder(),
                p.getAmount(),
                p.getStatus(),
                p.getMethod(),
                p.getReceiptKey() != null,
                p.getDueAt(),
                p.getMarkedPaidAt(),
                p.getConfirmedAt(),
                p.getAutoConfirmAt(),
                p.getConfirmedBy(),
                requisites);
    }

    private void publish(String type, StagePayment p, boolean auto) {
        eventPublisher.publishEvent(new PaymentEvent(
                type,
                p.getId(),
                p.getMilestone().getOrder().getId(),
                p.getMilestone().getId(),
                p.getAmount(),
                auto));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private static String link(Order order) {
        return "/orders/" + order.getId();
    }

    private String autoConfirmHint(StagePayment p) {
        if (!properties.getAutoConfirm().isEnabled() || p.getAutoConfirmAt() == null) {
            return "";
        }
        return " Иначе оплата подтвердится автоматически "
                + p.getAutoConfirmAt().format(DATE) + ".";
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static String formatAmount(BigDecimal amount) {
        return String.format(Locale.ROOT, "%,d", amount.longValue()).replace(',', ' ');
    }
}
