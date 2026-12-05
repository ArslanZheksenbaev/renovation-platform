package kz.stroycheck.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kz.stroycheck.dto.OrderResponseDto;
import kz.stroycheck.entity.BrigadeProfile;
import kz.stroycheck.entity.MilestoneSplitProposal;
import kz.stroycheck.entity.Order;
import kz.stroycheck.entity.OrderResponse;
import kz.stroycheck.entity.OrderResponseStatus;
import kz.stroycheck.entity.User;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.ReviewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Builds {@link OrderResponseDto} (response + brigade card). Call inside a transaction: it reads lazy fields.
 */
@Component
@RequiredArgsConstructor
public class OrderResponseAssembler {

    private final BrigadeRepository brigadeRepository;
    private final ReviewRepository reviewRepository;

    public List<OrderResponseDto> toDtos(List<OrderResponse> responses) {
        if (responses.isEmpty()) {
            return List.of();
        }
        List<UUID> brigadeIds =
                responses.stream().map(r -> r.getBrigade().getId()).distinct().toList();
        Map<UUID, BrigadeProfile> profiles = brigadeRepository.findByUserIdIn(brigadeIds).stream()
                .collect(Collectors.toMap(p -> p.getUser().getId(), Function.identity(), (a, b) -> a));
        Map<UUID, Integer> reviewCounts = new HashMap<>();
        return responses.stream()
                .map(r -> {
                    UUID brigadeId = r.getBrigade().getId();
                    int reviews =
                            reviewCounts.computeIfAbsent(brigadeId, id -> (int) reviewRepository.countByRevieweeId(id));
                    return toDto(r, profiles.get(brigadeId), reviews);
                })
                .toList();
    }

    public OrderResponseDto toDto(OrderResponse response) {
        return toDtos(List.of(response)).get(0);
    }

    private static OrderResponseDto toDto(OrderResponse r, BrigadeProfile profile, int reviewsCount) {
        Order order = r.getOrder();
        User user = r.getBrigade();
        List<OrderResponseDto.Item> items = r.getItems() == null
                ? List.of()
                : r.getItems().stream()
                        .map(i -> new OrderResponseDto.Item(
                                UUID.fromString(i.get(MilestoneSplitProposal.KEY_MILESTONE_ID)),
                                i.get(MilestoneSplitProposal.KEY_TITLE),
                                toLong(i.get(MilestoneSplitProposal.KEY_OLD_AMOUNT)),
                                toLong(i.get(MilestoneSplitProposal.KEY_AMOUNT)),
                                toDate(i.get(MilestoneSplitProposal.KEY_OLD_DUE_DATE)),
                                toDate(i.get(MilestoneSplitProposal.KEY_DUE_DATE))))
                        .toList();
        boolean stale = r.getStatus() == OrderResponseStatus.PENDING
                && !Objects.equals(r.getBaseRevision(), order.getMilestonesRevision());
        OrderResponseDto.Brigade card = new OrderResponseDto.Brigade(
                user.getId(),
                profile != null ? profile.getId() : null,
                user.getFullName(),
                user.getAvatarUrl(),
                profile != null && Boolean.TRUE.equals(profile.getIsVerified()),
                profile != null ? profile.getRating() : null,
                reviewsCount,
                profile != null && profile.getTotalOrders() != null ? profile.getTotalOrders() : 0,
                profile != null ? profile.getExperienceYears() : null,
                profile != null && profile.getSpecializations() != null ? profile.getSpecializations() : List.of());
        return new OrderResponseDto(
                r.getId(),
                order.getId(),
                order.getTitle(),
                order.getCity(),
                order.getTotalAmount(),
                order.getStatus(),
                card,
                r.getItems() == null,
                items,
                r.getComment(),
                r.getStatus(),
                stale,
                r.getBaseRevision(),
                r.getDecisionReason(),
                r.getCreatedAt(),
                edited(r) ? r.getUpdatedAt() : null,
                r.getDecidedAt());
    }

    /** {@code updatedAt} equals {@code createdAt} (to the second) until the response is changed. */
    private static boolean edited(OrderResponse r) {
        return r.getUpdatedAt() != null
                && r.getCreatedAt() != null
                && r.getUpdatedAt().isAfter(r.getCreatedAt().plusSeconds(1));
    }

    private static Long toLong(String s) {
        return s != null ? Long.valueOf(s) : null;
    }

    private static LocalDate toDate(String s) {
        return s != null ? LocalDate.parse(s) : null;
    }
}
