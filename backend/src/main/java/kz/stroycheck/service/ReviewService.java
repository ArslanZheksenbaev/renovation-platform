package kz.stroycheck.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.dto.CreateReviewRequest;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.ReviewDto;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.exception.ResourceNotFoundException;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.ReviewRepository;
import kz.stroycheck.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for handling reviews after an order is completed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewService {

    private final ReviewRepository reviewRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final BrigadeRepository brigadeRepository;
    private final NotificationService notificationService;

    @Transactional
    public ReviewDto createReview(UUID reviewerId, CreateReviewRequest request) {
        Order order = orderRepository
                .findById(request.orderId())
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.ORDER_NOT_FOUND));

        if (order.getStatus() != OrderStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.REVIEW_ORDER_NOT_COMPLETED);
        }

        if (reviewRepository.existsByOrderIdAndReviewerId(order.getId(), reviewerId)) {
            throw new BusinessException(ErrorCode.REVIEW_ALREADY_EXISTS);
        }

        User reviewer = userRepository
                .findById(reviewerId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND));

        User reviewee;
        if (order.getCustomer().getId().equals(reviewerId)) {
            reviewee = order.getBrigade();
        } else if (order.getBrigade() != null && order.getBrigade().getId().equals(reviewerId)) {
            reviewee = order.getCustomer();
        } else {
            throw new BusinessException(ErrorCode.GENERAL_FORBIDDEN, "You did not participate in this order");
        }

        Review review = Review.builder()
                .order(order)
                .reviewer(reviewer)
                .reviewee(reviewee)
                .rating(request.rating())
                .comment(request.comment())
                .build();

        review = reviewRepository.save(review);

        if (reviewee.getRole() == UserRole.BRIGADE) {
            updateBrigadeRating(reviewee.getId());
        }

        log.info("Review created: id={}, orderId={}", review.getId(), order.getId());

        notificationService.send(
                reviewee.getId(),
                kz.stroycheck.entity.NotificationState.REVIEW,
                "Новый отзыв",
                "Вы получили новый отзыв (" + request.rating() + " звёзд) по заказу «" + order.getTitle() + "».",
                "/orders/" + order.getId());

        return toDto(review);
    }

    @Transactional(readOnly = true)
    public PageResponse<ReviewDto> getReviewsForUser(UUID userId, int page, int size) {
        PageRequest pageRequest =
                kz.stroycheck.util.PageUtils.createPageRequest(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Review> reviews = reviewRepository.findByRevieweeId(userId, pageRequest);

        List<ReviewDto> items = reviews.getContent().stream().map(this::toDto).toList();

        return PageResponse.of(items, reviews.getTotalElements(), page, size);
    }

    private void updateBrigadeRating(UUID brigadeUserId) {
        brigadeRepository.findByUserId(brigadeUserId).ifPresent(profile -> {
            Double avg = reviewRepository.findAverageRatingByRevieweeId(brigadeUserId);
            if (avg != null) {
                profile.setRating(BigDecimal.valueOf(avg).setScale(2, RoundingMode.HALF_UP));
                brigadeRepository.save(profile);
            }
        });
    }

    private ReviewDto toDto(Review r) {
        return new ReviewDto(
                r.getId(),
                r.getOrder().getId(),
                r.getReviewer().getId(),
                r.getReviewer().getFullName(),
                r.getReviewee().getId(),
                r.getRating(),
                r.getComment(),
                r.getCreatedAt());
    }
}
