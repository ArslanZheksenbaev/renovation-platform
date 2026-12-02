package kz.stroycheck.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import kz.stroycheck.config.ResponsesProperties;
import kz.stroycheck.dto.MilestoneDto;
import kz.stroycheck.dto.OrderFeedDto;
import kz.stroycheck.dto.OrderFeedListDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderResponse;
import kz.stroycheck.entity.OrderResponseStatus;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.entity.Specialization;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.mapper.MilestoneMapper;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.MilestoneRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.OrderResponseRepository;
import kz.stroycheck.util.PageUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Feed of published orders for verified brigades and the order card as the brigade sees it before being chosen
 * (TZ-4, section 6). The address and the customer's contacts are never part of these DTOs.
 */
@Service
@RequiredArgsConstructor
public class OrderFeedService {

    private final OrderRepository orderRepository;
    private final OrderResponseRepository responseRepository;
    private final BrigadeRepository brigadeRepository;
    private final MilestoneRepository milestoneRepository;
    private final OrderResponseAssembler assembler;
    private final MilestoneMapper milestoneMapper;
    private final ResponsesProperties properties;
    private final Clock clock;

    /**
     * @param city              {@code null}/blank: the brigade's own city
     * @param specializations   {@code null}/empty: the specializations of the brigade's profile
     * @param anySpecialization {@code true}: do not filter by specializations
     * @param sort              {@code amount} or (default) {@code new}
     */
    @Transactional(readOnly = true)
    public PageResponse<OrderFeedListDto> feed(
            UUID brigadeUserId,
            String city,
            List<Specialization> specializations,
            boolean anySpecialization,
            String sort,
            int page,
            int size) {
        properties.requireEnabled();
        BrigadeProfile profile = requireVerified(brigadeUserId);

        String effectiveCity = city != null && !city.isBlank()
                ? city.trim()
                : profile.getUser().getCity();
        List<Specialization> specs = specializations != null && !specializations.isEmpty()
                ? specializations
                : (profile.getSpecializations() != null ? profile.getSpecializations() : List.<Specialization>of());
        boolean any = anySpecialization || specs.isEmpty();
        String specsCsv = specs.stream().map(Enum::name).collect(Collectors.joining(","));

        Page<Order> orders = orderRepository.findFeed(
                OffsetDateTime.now(clock),
                effectiveCity,
                any,
                specsCsv,
                "amount".equalsIgnoreCase(sort) ? "amount" : "new",
                PageUtils.createPageRequest(page, size));

        List<UUID> ids = orders.getContent().stream().map(Order::getId).toList();
        Map<UUID, Integer> counts = pendingCounts(ids);
        Map<UUID, OrderResponseStatus> mine = myStatuses(brigadeUserId, orders.getContent());
        Map<UUID, Integer> milestoneCounts = milestoneCounts(ids);
        if (!ids.isEmpty()) {
            // fetch the customers of the whole page in one query
            orderRepository.findByIdInWithCustomer(ids);
        }

        List<OrderFeedListDto> items = orders.getContent().stream()
                .map(o -> {
                    int count = counts.getOrDefault(o.getId(), 0);
                    return new OrderFeedListDto(
                            o.getId(),
                            o.getTitle(),
                            o.getCity(),
                            o.getTotalAmount(),
                            o.getSpecializations(),
                            milestoneCounts.getOrDefault(o.getId(), 0),
                            o.getPublishedAt(),
                            o.getPublicationExpiresAt(),
                            count,
                            count < properties.getMaxPerOrder(),
                            mine.get(o.getId()),
                            firstName(o.getCustomer().getFullName()));
                })
                .toList();
        return PageResponse.of(items, orders.getTotalElements(), page, size);
    }

    /** The order card for the brigade: a published order, or any order the brigade has responded to. */
    @Transactional(readOnly = true)
    public OrderFeedDto card(UUID orderId, UUID brigadeUserId) {
        properties.requireEnabled();
        requireVerified(brigadeUserId);
        Order order = orderRepository
                .findByIdWithMilestones(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));
        OrderResponse mine = responseRepository
                .findFirstByOrderIdAndBrigadeIdOrderByCreatedAtDesc(orderId, brigadeUserId)
                .orElse(null);
        if (order.getStatus() != OrderStatus.PUBLISHED && mine == null) {
            throw new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND);
        }

        int count = (int) responseRepository.countByOrderIdAndStatus(orderId, OrderResponseStatus.PENDING);
        List<MilestoneDto> milestones =
                order.getMilestones().stream().map(this::withoutMedia).toList();
        long completed =
                orderRepository.countByCustomerIdAndStatus(order.getCustomer().getId(), OrderStatus.COMPLETED);
        return new OrderFeedDto(
                order.getId(),
                order.getTitle(),
                order.getDescription(),
                order.getCity(),
                order.getTotalAmount(),
                order.getSpecializations(),
                milestones,
                order.getMilestonesRevision(),
                order.getPublishedAt(),
                order.getPublicationExpiresAt(),
                order.getStatus(),
                count,
                count < properties.getMaxPerOrder(),
                new OrderFeedDto.Customer(
                        firstName(order.getCustomer().getFullName()),
                        order.getCustomer().getCreatedAt(),
                        completed),
                mine != null ? assembler.toDto(mine) : null);
    }

    // ── helpers ──────────────────────────────────────────────────────────

    private MilestoneDto withoutMedia(kz.stroycheck.entity.Milestone m) {
        MilestoneDto d = milestoneMapper.toDto(m);
        return new MilestoneDto(
                d.id(),
                d.orderId(),
                d.title(),
                d.description(),
                d.amount(),
                d.percentOfTotal(),
                d.sortOrder(),
                d.status(),
                d.dueDate(),
                d.submittedAt(),
                d.confirmedAt(),
                d.autoConfirmAt(),
                d.createdAt(),
                d.disputeReason(),
                List.of(),
                d.reworkCount(),
                d.reworkDueAt(),
                d.criteria());
    }

    private Map<UUID, Integer> pendingCounts(Collection<UUID> orderIds) {
        Map<UUID, Integer> counts = new HashMap<>();
        if (orderIds.isEmpty()) {
            return counts;
        }
        for (Object[] row : responseRepository.countPendingByOrderIds(orderIds)) {
            counts.put((UUID) row[0], ((Number) row[1]).intValue());
        }
        return counts;
    }

    private Map<UUID, Integer> milestoneCounts(Collection<UUID> orderIds) {
        Map<UUID, Integer> counts = new HashMap<>();
        if (orderIds.isEmpty()) {
            return counts;
        }
        for (Object[] row : milestoneRepository.countByOrderIds(orderIds)) {
            counts.put((UUID) row[0], ((Number) row[1]).intValue());
        }
        return counts;
    }

    /**
     * The brigade's response status per order within the CURRENT publication: PENDING or SELECTED, or REJECTED if
     * the rejection came after the order was last published. Older WITHDRAWN/CLOSED/EXPIRED/REJECTED responses
     * give nothing. Rows come oldest first, so the latest relevant one wins.
     */
    private Map<UUID, OrderResponseStatus> myStatuses(UUID brigadeUserId, List<Order> orders) {
        Map<UUID, OrderResponseStatus> statuses = new HashMap<>();
        if (orders.isEmpty()) {
            return statuses;
        }
        Map<UUID, OffsetDateTime> publishedAt = new HashMap<>();
        orders.forEach(o -> publishedAt.put(o.getId(), o.getPublishedAt()));
        for (Object[] row : responseRepository.findStatusesByBrigadeAndOrderIds(brigadeUserId, publishedAt.keySet())) {
            UUID orderId = (UUID) row[0];
            OrderResponseStatus status = (OrderResponseStatus) row[1];
            OffsetDateTime decidedAt = (OffsetDateTime) row[2];
            OffsetDateTime published = publishedAt.get(orderId);
            boolean relevant = status == OrderResponseStatus.PENDING
                    || status == OrderResponseStatus.SELECTED
                    || (status == OrderResponseStatus.REJECTED
                            && decidedAt != null
                            && published != null
                            && !decidedAt.isBefore(published));
            if (relevant) {
                statuses.put(orderId, status);
            }
        }
        return statuses;
    }

    private BrigadeProfile requireVerified(UUID brigadeUserId) {
        BrigadeProfile profile = brigadeRepository.findByUserId(brigadeUserId).orElse(null);
        if (profile == null || !Boolean.TRUE.equals(profile.getIsVerified())) {
            throw new BusinessException(ErrorCode.BRIGADE_NOT_VERIFIED);
        }
        return profile;
    }

    static String firstName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return "";
        }
        return fullName.trim().split("\\s+")[0];
    }
}
