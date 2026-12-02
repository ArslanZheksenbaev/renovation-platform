package kz.stroycheck.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import kz.stroycheck.config.ResponsesProperties;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.NotificationState;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.Specialization;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * "New order in your city" notifications to verified brigades of the same city with a matching specialization
 * (TZ-4, section 10). Meant to be run off the request thread after the publication is committed; deliberately not
 * transactional (every repository call and every notification has its own short transaction).
 * <p>
 * A brigade gets at most {@code stroycheck.responses.feed-notifications-per-day} such notifications per day (counter
 * in Redis until the end of the day); the other orders it finds in the feed.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NewOrderBroadcaster {

    static final String COUNTER_PREFIX = "feed-notifications:";
    private static final int PAGE_SIZE = 200;

    private final OrderRepository orderRepository;
    private final BrigadeRepository brigadeRepository;
    private final NotificationService notificationService;
    private final StringRedisTemplate redisTemplate;
    private final ResponsesProperties properties;
    private final Clock clock;

    /** @return number of brigades notified */
    public int broadcast(UUID orderId) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null || order.getCity() == null) {
            return 0;
        }
        int sent = 0;
        for (int page = 0; ; page++) {
            List<BrigadeProfile> profiles =
                    brigadeRepository.findVerifiedByCityIgnoreCase(order.getCity(), PageRequest.of(page, PAGE_SIZE));
            for (BrigadeProfile profile : profiles) {
                try {
                    if (matches(profile, order)
                            && withinDailyLimit(profile.getUser().getId())) {
                        notificationService.send(
                                profile.getUser().getId(),
                                NotificationState.ORDER,
                                "Новый заказ в вашем городе",
                                "Новый заказ в вашем городе: «" + order.getTitle() + "», "
                                        + formatAmount(order.getTotalAmount()) + " ₸",
                                "/feed/" + order.getId());
                        sent++;
                    }
                } catch (Exception e) {
                    log.warn(
                            "New-order notification failed: orderId={}, brigadeId={}: {}",
                            orderId,
                            profile.getUser().getId(),
                            e.getMessage());
                }
            }
            if (profiles.size() < PAGE_SIZE) {
                break;
            }
        }
        log.info("New-order notifications sent: orderId={}, brigades={}", orderId, sent);
        return sent;
    }

    private static boolean matches(BrigadeProfile profile, Order order) {
        if (profile.getUser().getId().equals(order.getCustomer().getId())) {
            return false;
        }
        List<Specialization> wanted = order.getSpecializations();
        List<Specialization> have = profile.getSpecializations();
        if (wanted == null || wanted.isEmpty() || have == null) {
            return false;
        }
        return wanted.stream().anyMatch(have::contains);
    }

    /** Counts this notification against the brigade's daily limit; {@code false} when the limit is used up. */
    private boolean withinDailyLimit(UUID brigadeUserId) {
        int limit = properties.getFeedNotificationsPerDay();
        if (limit <= 0) {
            return false;
        }
        ZonedDateTime now = ZonedDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        String key = COUNTER_PREFIX + brigadeUserId + ":" + today;
        Long count = redisTemplate.opsForValue().increment(key);
        if (count == null) {
            return false;
        }
        if (count == 1L) {
            // the counter lives until the end of the day
            redisTemplate.expire(key, Duration.between(now, today.plusDays(1).atStartOfDay(now.getZone())));
        }
        return count <= limit;
    }

    static String formatAmount(Long amount) {
        return String.format(Locale.ROOT, "%,d", amount == null ? 0L : amount).replace(',', ' ');
    }
}
