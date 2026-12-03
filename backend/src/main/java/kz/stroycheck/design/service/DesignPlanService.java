package kz.stroycheck.design.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.dto.DesignQuotaDto;
import kz.stroycheck.design.dto.SubscriptionDto;
import kz.stroycheck.design.entity.DesignGenerationStatus;
import kz.stroycheck.design.entity.DesignPlan;
import kz.stroycheck.design.entity.SubscriptionSource;
import kz.stroycheck.design.entity.UserSubscription;
import kz.stroycheck.design.repository.DesignGenerationRepository;
import kz.stroycheck.design.repository.DesignQuotaUsageRepository;
import kz.stroycheck.design.repository.UserSubscriptionRepository;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Plans, limits and quota of the design generation (TZ-9, p. 4.2) and the manual issue of PRO by an admin.
 * The FREE month is the calendar month in Asia/Almaty.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DesignPlanService {

    static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");
    private static final java.util.Set<DesignGenerationStatus> ACTIVE_STATUSES =
            EnumSet.of(DesignGenerationStatus.QUEUED, DesignGenerationStatus.PROCESSING);

    private final DesignProperties properties;
    private final UserSubscriptionRepository subscriptionRepository;
    private final DesignQuotaUsageRepository quotaRepository;
    private final DesignGenerationRepository generationRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    /** The plan in force for a user now, with its limits and the quota period. */
    public record PlanInfo(
            DesignPlan plan,
            UUID subscriptionId,
            String periodKey,
            int limit,
            int maxActive,
            OffsetDateTime periodEndsAt,
            OffsetDateTime subscriptionEndsAt) {}

    @Transactional(readOnly = true)
    public PlanInfo currentPlan(UUID userId) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        List<UserSubscription> active = subscriptionRepository.findActive(userId, now);
        if (!active.isEmpty()) {
            // overlapping subscriptions: the one that ends later wins
            UserSubscription sub = active.stream()
                    .max(java.util.Comparator.comparing(UserSubscription::getEndsAt))
                    .orElseThrow();
            DesignProperties.Pro pro = properties.getPlans().getPro();
            return new PlanInfo(
                    DesignPlan.PRO,
                    sub.getId(),
                    "PRO:" + sub.getId(),
                    pro.getGenerationsPerPeriod(),
                    pro.getMaxActive(),
                    sub.getEndsAt(),
                    sub.getEndsAt());
        }
        DesignProperties.Free free = properties.getPlans().getFree();
        return new PlanInfo(
                DesignPlan.FREE,
                null,
                freePeriodKey(now),
                free.getGenerationsPerMonth(),
                free.getMaxActive(),
                freePeriodEnd(now),
                null);
    }

    /** {@code FREE:2026-11}: the month of {@code now} in Asia/Almaty. */
    static String freePeriodKey(OffsetDateTime now) {
        return "FREE:" + YearMonth.from(now.atZoneSameInstant(ALMATY));
    }

    /** The first moment of the next month in Asia/Almaty. */
    static OffsetDateTime freePeriodEnd(OffsetDateTime now) {
        ZonedDateTime local = now.atZoneSameInstant(ALMATY);
        return local.toLocalDate()
                .withDayOfMonth(1)
                .plusMonths(1)
                .atStartOfDay(ALMATY)
                .toOffsetDateTime();
    }

    /**
     * Creates the row of the period if needed and locks it until the end of the transaction, so that the checks
     * and the charge of parallel requests of one user happen one after another.
     */
    @Transactional
    public void lockPeriod(UUID userId, PlanInfo plan) {
        quotaRepository.insertIfAbsent(userId, plan.periodKey());
        quotaRepository.lockRow(userId, plan.periodKey());
    }

    /**
     * Takes one generation of the period with a single UPDATE; 0 rows means the limit is reached (DESIGN_002).
     * Joins the transaction of the caller: if the generation cannot be saved afterwards, the charge rolls back.
     */
    @Transactional
    public void consume(UUID userId, PlanInfo plan) {
        quotaRepository.insertIfAbsent(userId, plan.periodKey());
        if (quotaRepository.tryConsume(userId, plan.periodKey(), plan.limit()) == 0) {
            throw new BusinessException(
                    ErrorCode.DESIGN_QUOTA_EXCEEDED,
                    ErrorCode.DESIGN_QUOTA_EXCEEDED.getDefaultMessage(),
                    Map.of(
                            "plan", plan.plan().name(),
                            "limit", String.valueOf(plan.limit()),
                            "periodEndsAt", plan.periodEndsAt().toString()));
        }
    }

    /** Gives one generation back to the period it was taken from. */
    @Transactional
    public void refund(UUID userId, String periodKey) {
        quotaRepository.refund(userId, periodKey);
    }

    @Transactional(readOnly = true)
    public DesignQuotaDto quota(UUID userId) {
        PlanInfo plan = currentPlan(userId);
        int used = quotaRepository.findUsed(userId, plan.periodKey()).orElse(0);
        long active = generationRepository.countByUserIdAndStatusIn(userId, ACTIVE_STATUSES);
        return new DesignQuotaDto(
                plan.plan(),
                plan.limit(),
                used,
                Math.max(plan.limit() - used, 0),
                plan.periodEndsAt(),
                plan.subscriptionEndsAt(),
                active,
                plan.maxActive());
    }

    // ── Admin: manual PRO (TZ-9, p. 5.7) ────────────────────────────────────────────────

    /**
     * Issues PRO for {@code days}. When the user already has a subscription that has not ended, the new one
     * starts when the latest of them ends (renewal), otherwise now.
     */
    @Transactional
    public SubscriptionDto grant(UUID adminId, String email, int days, String comment) {
        User user = userRepository
                .findByEmail(email == null ? "" : email.trim())
                .filter(u -> u.getRole() == UserRole.CUSTOMER)
                .orElseThrow(() -> new BusinessException(ErrorCode.DESIGN_INVALID_USER));
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime startsAt =
                subscriptionRepository.findLatestEnd(user.getId(), now).orElse(now);
        UserSubscription saved = subscriptionRepository.save(UserSubscription.builder()
                .userId(user.getId())
                .plan(DesignPlan.PRO)
                .startsAt(startsAt)
                .endsAt(startsAt.plusDays(days))
                .source(SubscriptionSource.ADMIN)
                .grantedBy(adminId)
                .comment(comment == null || comment.isBlank() ? null : comment.trim())
                .createdAt(now)
                .build());
        log.info(
                "PRO issued: user={}, subscription={}, days={}, by admin={}",
                user.getId(),
                saved.getId(),
                days,
                adminId);
        return toDto(saved, user.getEmail(), now);
    }

    @Transactional(readOnly = true)
    public List<SubscriptionDto> list(String email) {
        User user = userRepository
                .findByEmail(email == null ? "" : email.trim())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));
        OffsetDateTime now = OffsetDateTime.now(clock);
        return subscriptionRepository.findByUserIdOrderByStartsAtDesc(user.getId()).stream()
                .map(s -> toDto(s, user.getEmail(), now))
                .toList();
    }

    @Transactional
    public SubscriptionDto revoke(UUID subscriptionId, String comment) {
        UserSubscription sub = subscriptionRepository
                .findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.DESIGN_NOT_FOUND, "Subscription not found"));
        OffsetDateTime now = OffsetDateTime.now(clock);
        if (sub.getRevokedAt() == null) {
            sub.setRevokedAt(now);
            if (comment != null && !comment.isBlank()) {
                String merged = (sub.getComment() == null ? "" : sub.getComment() + " | ") + "отзыв: " + comment.trim();
                sub.setComment(merged.length() > 500 ? merged.substring(0, 500) : merged);
            }
            subscriptionRepository.save(sub);
            log.info("PRO revoked: subscription={}, user={}", sub.getId(), sub.getUserId());
        }
        String email =
                userRepository.findById(sub.getUserId()).map(User::getEmail).orElse(null);
        return toDto(sub, email, now);
    }

    private SubscriptionDto toDto(UserSubscription s, String email, OffsetDateTime now) {
        boolean active = s.getRevokedAt() == null
                && !s.getStartsAt().isAfter(now)
                && s.getEndsAt().isAfter(now);
        return new SubscriptionDto(
                s.getId(),
                s.getUserId(),
                email,
                s.getPlan(),
                s.getStartsAt(),
                s.getEndsAt(),
                s.getSource(),
                s.getComment(),
                s.getRevokedAt(),
                active,
                s.getCreatedAt());
    }
}
