package kz.stroycheck.design.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.design.DesignTestSupport;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.dto.DesignQuotaDto;
import kz.stroycheck.design.dto.SubscriptionDto;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DesignPlanServiceTest {

    // 2026-11-28 10:00 in Almaty (UTC+5)
    private static final String NOW = "2026-11-28T05:00:00Z";

    @Mock
    private UserSubscriptionRepository subscriptionRepository;

    @Mock
    private DesignQuotaUsageRepository quotaRepository;

    @Mock
    private DesignGenerationRepository generationRepository;

    @Mock
    private UserRepository userRepository;

    private DesignProperties properties;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        properties = DesignTestSupport.properties();
    }

    private DesignPlanService service(String instant) {
        Clock clock = DesignTestSupport.clockAt(instant);
        return new DesignPlanService(
                properties, subscriptionRepository, quotaRepository, generationRepository, userRepository, clock);
    }

    private UserSubscription subscription(OffsetDateTime starts, OffsetDateTime ends) {
        return UserSubscription.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .plan(DesignPlan.PRO)
                .startsAt(starts)
                .endsAt(ends)
                .source(SubscriptionSource.ADMIN)
                .build();
    }

    @Test
    void noSubscription_isFreeWithLimitsFromConfiguration() {
        when(subscriptionRepository.findActive(eq(userId), any())).thenReturn(List.of());

        DesignPlanService.PlanInfo plan = service(NOW).currentPlan(userId);

        assertEquals(DesignPlan.FREE, plan.plan());
        assertEquals(3, plan.limit());
        assertEquals(1, plan.maxActive());
        assertEquals("FREE:2026-11", plan.periodKey());
        assertNull(plan.subscriptionId());
        assertNull(plan.subscriptionEndsAt());
    }

    @Test
    void freeLimitsComeFromConfiguration_notFromCode() {
        properties.getPlans().getFree().setGenerationsPerMonth(7);
        properties.getPlans().getFree().setMaxActive(4);
        when(subscriptionRepository.findActive(eq(userId), any())).thenReturn(List.of());

        DesignPlanService.PlanInfo plan = service(NOW).currentPlan(userId);

        assertEquals(7, plan.limit());
        assertEquals(4, plan.maxActive());
    }

    @Test
    void activeSubscription_isProWithPeriodByTheSubscription() {
        OffsetDateTime now = OffsetDateTime.parse(NOW);
        UserSubscription sub = subscription(now.minusDays(5), now.plusDays(25));
        when(subscriptionRepository.findActive(eq(userId), any())).thenReturn(List.of(sub));

        DesignPlanService.PlanInfo plan = service(NOW).currentPlan(userId);

        assertEquals(DesignPlan.PRO, plan.plan());
        assertEquals(50, plan.limit());
        assertEquals(2, plan.maxActive());
        assertEquals("PRO:" + sub.getId(), plan.periodKey());
        assertEquals(sub.getEndsAt(), plan.periodEndsAt());
        assertEquals(sub.getEndsAt(), plan.subscriptionEndsAt());
    }

    @Test
    void overlappingSubscriptions_theOneEndingLaterWins() {
        OffsetDateTime now = OffsetDateTime.parse(NOW);
        UserSubscription early = subscription(now.minusDays(10), now.plusDays(2));
        UserSubscription late = subscription(now.minusDays(1), now.plusDays(29));
        when(subscriptionRepository.findActive(eq(userId), any())).thenReturn(List.of(early, late));

        assertEquals("PRO:" + late.getId(), service(NOW).currentPlan(userId).periodKey());
    }

    @Test
    void periodKey_lastSecondOfMonthInAlmaty() {
        // 2026-11-30 23:59:59 Almaty = 18:59:59Z
        when(subscriptionRepository.findActive(eq(userId), any())).thenReturn(List.of());

        DesignPlanService.PlanInfo plan = service("2026-11-30T18:59:59Z").currentPlan(userId);

        assertEquals("FREE:2026-11", plan.periodKey());
        assertEquals(
                OffsetDateTime.parse("2026-12-01T00:00:00+05:00").toInstant(),
                plan.periodEndsAt().toInstant());
    }

    @Test
    void periodKey_firstSecondOfNextMonthInAlmaty_whileUtcIsStillOldMonth() {
        // 2026-12-01 00:00:00 Almaty = 2026-11-30T19:00:00Z
        when(subscriptionRepository.findActive(eq(userId), any())).thenReturn(List.of());

        DesignPlanService.PlanInfo plan = service("2026-11-30T19:00:00Z").currentPlan(userId);

        assertEquals("FREE:2026-12", plan.periodKey());
        assertEquals(
                OffsetDateTime.parse("2027-01-01T00:00:00+05:00").toInstant(),
                plan.periodEndsAt().toInstant());
    }

    @Test
    void consume_takesOneGenerationOfThePeriod() {
        when(quotaRepository.tryConsume(userId, "FREE:2026-11", 3)).thenReturn(1);
        DesignPlanService.PlanInfo plan = new DesignPlanService.PlanInfo(
                DesignPlan.FREE, null, "FREE:2026-11", 3, 1, OffsetDateTime.parse("2026-12-01T00:00:00+05:00"), null);

        service(NOW).consume(userId, plan);

        verify(quotaRepository).insertIfAbsent(userId, "FREE:2026-11");
        verify(quotaRepository).tryConsume(userId, "FREE:2026-11", 3);
    }

    @Test
    void consume_atTheLimit_isPaymentRequiredWithDetails() {
        when(quotaRepository.tryConsume(eq(userId), anyString(), anyInt())).thenReturn(0);
        OffsetDateTime end = OffsetDateTime.parse("2026-12-01T00:00:00+05:00");
        DesignPlanService.PlanInfo plan =
                new DesignPlanService.PlanInfo(DesignPlan.FREE, null, "FREE:2026-11", 3, 1, end, null);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> service(NOW).consume(userId, plan));

        assertEquals(ErrorCode.DESIGN_QUOTA_EXCEEDED, ex.getErrorCode());
        assertEquals("DESIGN_002", ex.getErrorCode().getCode());
        assertEquals("FREE", ex.getDetails().get("plan"));
        assertEquals("3", ex.getDetails().get("limit"));
        assertEquals(end.toString(), ex.getDetails().get("periodEndsAt"));
    }

    @Test
    void lockPeriod_createsTheRowAndLocksIt() {
        DesignPlanService.PlanInfo plan = new DesignPlanService.PlanInfo(
                DesignPlan.FREE, null, "FREE:2026-11", 3, 1, OffsetDateTime.parse("2026-12-01T00:00:00+05:00"), null);

        service(NOW).lockPeriod(userId, plan);

        var order = inOrder(quotaRepository);
        order.verify(quotaRepository).insertIfAbsent(userId, "FREE:2026-11");
        order.verify(quotaRepository).lockRow(userId, "FREE:2026-11");
    }

    @Test
    void refund_goesToThePeriodItWasTakenFrom() {
        service(NOW).refund(userId, "PRO:abc");

        verify(quotaRepository).refund(userId, "PRO:abc");
    }

    @Test
    void quota_remainingIsLimitMinusUsed_neverNegative() {
        when(subscriptionRepository.findActive(eq(userId), any())).thenReturn(List.of());
        when(quotaRepository.findUsed(userId, "FREE:2026-11")).thenReturn(Optional.of(5));
        when(generationRepository.countByUserIdAndStatusIn(eq(userId), any())).thenReturn(1L);

        DesignQuotaDto quota = service(NOW).quota(userId);

        assertEquals(DesignPlan.FREE, quota.plan());
        assertEquals(3, quota.limit());
        assertEquals(5, quota.used());
        assertEquals(0, quota.remaining());
        assertEquals(1, quota.activeGenerations());
        assertEquals(1, quota.maxActiveGenerations());
    }

    @Test
    void quota_unusedPeriodHasFullLimit() {
        when(subscriptionRepository.findActive(eq(userId), any())).thenReturn(List.of());
        when(quotaRepository.findUsed(userId, "FREE:2026-11")).thenReturn(Optional.empty());

        DesignQuotaDto quota = service(NOW).quota(userId);

        assertEquals(0, quota.used());
        assertEquals(3, quota.remaining());
    }

    // ── admin ────────────────────────────────────────────────────────────────────────

    private User customer() {
        User user = User.builder()
                .email("c@example.com")
                .role(UserRole.CUSTOMER)
                .phone("+77001112233")
                .fullName("C")
                .build();
        user.setId(userId);
        return user;
    }

    @Test
    void grant_startsNowWithoutSubscription() {
        when(userRepository.findByEmail("c@example.com")).thenReturn(Optional.of(customer()));
        when(subscriptionRepository.findLatestEnd(eq(userId), any())).thenReturn(Optional.empty());
        when(subscriptionRepository.save(any(UserSubscription.class))).thenAnswer(i -> i.getArgument(0));
        UUID admin = UUID.randomUUID();

        SubscriptionDto dto = service(NOW).grant(admin, "c@example.com", 30, " Kaspi 123 ");

        ArgumentCaptor<UserSubscription> saved = ArgumentCaptor.forClass(UserSubscription.class);
        verify(subscriptionRepository).save(saved.capture());
        UserSubscription sub = saved.getValue();
        assertEquals(OffsetDateTime.parse(NOW), sub.getStartsAt());
        assertEquals(OffsetDateTime.parse(NOW).plusDays(30), sub.getEndsAt());
        assertEquals(DesignPlan.PRO, sub.getPlan());
        assertEquals(SubscriptionSource.ADMIN, sub.getSource());
        assertEquals(admin, sub.getGrantedBy());
        assertEquals("Kaspi 123", sub.getComment());
        assertTrue(dto.active());
    }

    @Test
    void grant_renewalStartsWhenTheCurrentOneEnds() {
        OffsetDateTime currentEnd = OffsetDateTime.parse(NOW).plusDays(10);
        when(userRepository.findByEmail("c@example.com")).thenReturn(Optional.of(customer()));
        when(subscriptionRepository.findLatestEnd(eq(userId), any())).thenReturn(Optional.of(currentEnd));
        when(subscriptionRepository.save(any(UserSubscription.class))).thenAnswer(i -> i.getArgument(0));

        SubscriptionDto dto = service(NOW).grant(UUID.randomUUID(), "c@example.com", 30, null);

        assertEquals(currentEnd, dto.startsAt());
        assertEquals(currentEnd.plusDays(30), dto.endsAt());
        assertFalse(dto.active(), "the renewal has not started yet");
    }

    @Test
    void grant_unknownUser_isDesign007() {
        when(userRepository.findByEmail("x@example.com")).thenReturn(Optional.empty());

        BusinessException ex = assertThrows(
                BusinessException.class, () -> service(NOW).grant(UUID.randomUUID(), "x@example.com", 30, null));

        assertEquals(ErrorCode.DESIGN_INVALID_USER, ex.getErrorCode());
        verify(subscriptionRepository, never()).save(any());
    }

    @Test
    void grant_nonCustomer_isDesign007() {
        User brigade = customer();
        brigade.setRole(UserRole.BRIGADE);
        when(userRepository.findByEmail("c@example.com")).thenReturn(Optional.of(brigade));

        BusinessException ex = assertThrows(
                BusinessException.class, () -> service(NOW).grant(UUID.randomUUID(), "c@example.com", 30, null));

        assertEquals(ErrorCode.DESIGN_INVALID_USER, ex.getErrorCode());
    }

    @Test
    void revoke_setsRevokedAtAndKeepsTheReason() {
        UserSubscription sub = subscription(
                OffsetDateTime.parse(NOW).minusDays(1),
                OffsetDateTime.parse(NOW).plusDays(29));
        sub.setComment("Kaspi 1");
        when(subscriptionRepository.findById(sub.getId())).thenReturn(Optional.of(sub));
        when(userRepository.findById(userId)).thenReturn(Optional.of(customer()));

        SubscriptionDto dto = service(NOW).revoke(sub.getId(), "ошибка оплаты");

        assertEquals(OffsetDateTime.parse(NOW), sub.getRevokedAt());
        assertTrue(sub.getComment().contains("ошибка оплаты"));
        assertFalse(dto.active());
    }

    @Test
    void revoke_unknownSubscription_isNotFound() {
        UUID id = UUID.randomUUID();
        when(subscriptionRepository.findById(id)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service(NOW).revoke(id, null));
    }

    @Test
    void list_unknownEmail_isNotFound() {
        when(userRepository.findByEmail("none@example.com")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service(NOW).list("none@example.com"));
    }
}
