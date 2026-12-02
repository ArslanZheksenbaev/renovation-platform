package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.config.ResponsesProperties;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.NotificationState;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.Specialization;
import kz.stroycheck.entity.User;
import kz.stroycheck.entity.UserRole;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NewOrderBroadcasterTest {

    // 2026-11-25 10:00 in Almaty (UTC+5) is 05:00 UTC; the day ends in 14 hours
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-25T05:00:00Z"), ZoneId.of("Asia/Almaty"));

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private BrigadeRepository brigadeRepository;

    @Mock
    private NotificationService notificationService;

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOps;

    private final ResponsesProperties properties = new ResponsesProperties();
    private NewOrderBroadcaster broadcaster;
    private final UUID orderId = UUID.randomUUID();
    private Order order;

    @BeforeEach
    void setUp() {
        broadcaster = new NewOrderBroadcaster(
                orderRepository, brigadeRepository, notificationService, redis, properties, clock);
        User customer = User.builder().role(UserRole.CUSTOMER).build();
        customer.setId(UUID.randomUUID());
        order = Order.builder()
                .customer(customer)
                .title("Ремонт ванной")
                .city("Алматы")
                .totalAmount(300_000L)
                .specializations(List.of(Specialization.TILING, Specialization.PLUMBING))
                .build();
        order.setId(orderId);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.increment(anyString())).thenReturn(1L);
    }

    private BrigadeProfile profile(UUID userId, Specialization... specs) {
        User user = User.builder().role(UserRole.BRIGADE).city("Алматы").build();
        user.setId(userId);
        return BrigadeProfile.builder()
                .user(user)
                .isVerified(true)
                .specializations(List.of(specs))
                .build();
    }

    private void brigades(BrigadeProfile... profiles) {
        when(brigadeRepository.findVerifiedByCityIgnoreCase(eq("Алматы"), any(Pageable.class)))
                .thenReturn(List.of(profiles));
    }

    @Test
    void broadcast_NotifiesMatchingBrigadesOnly() {
        UUID match = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        brigades(profile(match, Specialization.TILING), profile(other, Specialization.ROOFING));

        assertEquals(1, broadcaster.broadcast(orderId));

        verify(notificationService)
                .send(
                        eq(match),
                        eq(NotificationState.ORDER),
                        anyString(),
                        eq("Новый заказ в вашем городе: «Ремонт ванной», 300 000 ₸"),
                        eq("/feed/" + orderId));
        verify(notificationService, never()).send(eq(other), any(), any(), any(), any());
    }

    @Test
    void broadcast_DailyLimitReached_SkipsBrigade() {
        UUID busy = UUID.randomUUID();
        UUID free = UUID.randomUUID();
        brigades(profile(busy, Specialization.TILING), profile(free, Specialization.TILING));
        when(valueOps.increment(org.mockito.ArgumentMatchers.contains(busy.toString())))
                .thenReturn(11L);

        assertEquals(1, broadcaster.broadcast(orderId));

        verify(notificationService, never()).send(eq(busy), any(), any(), any(), any());
        verify(notificationService).send(eq(free), any(), any(), any(), any());
    }

    @Test
    void broadcast_TenthNotificationOfTheDayIsStillSent() {
        UUID id = UUID.randomUUID();
        brigades(profile(id, Specialization.TILING));
        when(valueOps.increment(anyString())).thenReturn(10L);

        assertEquals(1, broadcaster.broadcast(orderId));
    }

    @Test
    void broadcast_FirstNotificationOfTheDaySetsCounterTtlUntilEndOfDay() {
        UUID id = UUID.randomUUID();
        brigades(profile(id, Specialization.TILING));

        broadcaster.broadcast(orderId);

        verify(redis).expire(eq(NewOrderBroadcaster.COUNTER_PREFIX + id + ":2026-11-25"), eq(Duration.ofHours(14)));
    }

    @Test
    void broadcast_NextNotificationsDoNotResetTtl() {
        UUID id = UUID.randomUUID();
        brigades(profile(id, Specialization.TILING));
        when(valueOps.increment(anyString())).thenReturn(2L);

        broadcaster.broadcast(orderId);

        verify(redis, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    void broadcast_LimitZero_NotifiesNobody() {
        properties.setFeedNotificationsPerDay(0);
        brigades(profile(UUID.randomUUID(), Specialization.TILING));

        assertEquals(0, broadcaster.broadcast(orderId));
        verify(notificationService, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void broadcast_CustomerIsNotNotifiedAboutOwnOrder() {
        brigades(profile(order.getCustomer().getId(), Specialization.TILING));

        assertEquals(0, broadcaster.broadcast(orderId));
    }

    @Test
    void broadcast_FailureForOneBrigadeDoesNotStopTheRest() {
        UUID broken = UUID.randomUUID();
        UUID fine = UUID.randomUUID();
        brigades(profile(broken, Specialization.TILING), profile(fine, Specialization.TILING));
        org.mockito.Mockito.doThrow(new IllegalStateException("boom"))
                .when(notificationService)
                .send(eq(broken), any(), any(), any(), any());

        assertEquals(1, broadcaster.broadcast(orderId));
        verify(notificationService).send(eq(fine), any(), any(), any(), any());
    }

    @Test
    void broadcast_PagesThroughAllBrigades() {
        List<BrigadeProfile> firstPage = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            firstPage.add(profile(UUID.randomUUID(), Specialization.ROOFING));
        }
        UUID last = UUID.randomUUID();
        when(brigadeRepository.findVerifiedByCityIgnoreCase(eq("Алматы"), any(Pageable.class)))
                .thenReturn(firstPage)
                .thenReturn(List.of(profile(last, Specialization.TILING)));

        assertEquals(1, broadcaster.broadcast(orderId));
        verify(notificationService).send(eq(last), any(), any(), any(), any());
    }

    @Test
    void broadcast_UnknownOrder_DoesNothing() {
        when(orderRepository.findById(orderId)).thenReturn(Optional.empty());

        assertEquals(0, broadcaster.broadcast(orderId));
    }

    @Test
    void formatAmount_GroupsThousandsWithSpaces() {
        assertEquals("300 000", NewOrderBroadcaster.formatAmount(300_000L));
        assertEquals("1 250 000", NewOrderBroadcaster.formatAmount(1_250_000L));
        assertEquals("999", NewOrderBroadcaster.formatAmount(999L));
    }
}
