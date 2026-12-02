package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kz.stroycheck.dto.CreateReviewRequest;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.ReviewDto;
import kz.stroycheck.entity.*;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import kz.stroycheck.repository.BrigadeRepository;
import kz.stroycheck.repository.OrderRepository;
import kz.stroycheck.repository.ReviewRepository;
import kz.stroycheck.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

@ExtendWith(MockitoExtension.class)
class ReviewServiceTest {

    @Mock
    private ReviewRepository reviewRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private BrigadeRepository brigadeRepository;

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private ReviewService reviewService;

    private Order testOrder;
    private User customer;
    private User brigade;
    private final UUID orderId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final UUID brigadeId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        customer = User.builder().fullName("C").role(UserRole.CUSTOMER).build();
        customer.setId(customerId);

        brigade = User.builder().fullName("B").role(UserRole.BRIGADE).build();
        brigade.setId(brigadeId);

        testOrder = Order.builder()
                .customer(customer)
                .brigade(brigade)
                .status(OrderStatus.COMPLETED)
                .build();
        testOrder.setId(orderId);
    }

    @Test
    void createReview_SuccessCustomerToBrigade() {
        CreateReviewRequest req = new CreateReviewRequest(orderId, (short) 5, "Great");

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(reviewRepository.existsByOrderIdAndReviewerId(orderId, customerId)).thenReturn(false);
        when(userRepository.findById(customerId)).thenReturn(Optional.of(customer));
        when(reviewRepository.save(any(Review.class))).thenAnswer(i -> {
            Review r = i.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });

        BrigadeProfile profile = BrigadeProfile.builder().build();
        when(brigadeRepository.findByUserId(brigadeId)).thenReturn(Optional.of(profile));
        when(reviewRepository.findAverageRatingByRevieweeId(brigadeId)).thenReturn(4.5);

        ReviewDto result = reviewService.createReview(customerId, req);

        assertNotNull(result);
        assertEquals((short) 5, result.rating());
        assertEquals(brigadeId, result.revieweeId());
        assertEquals(new BigDecimal("4.50"), profile.getRating());
        verify(brigadeRepository).save(profile);
    }

    @Test
    void createReview_SuccessBrigadeToCustomer() {
        CreateReviewRequest req = new CreateReviewRequest(orderId, (short) 4, "Good customer");

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(reviewRepository.existsByOrderIdAndReviewerId(orderId, brigadeId)).thenReturn(false);
        when(userRepository.findById(brigadeId)).thenReturn(Optional.of(brigade));
        when(reviewRepository.save(any(Review.class))).thenAnswer(i -> {
            Review r = i.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });

        ReviewDto result = reviewService.createReview(brigadeId, req);

        assertNotNull(result);
        assertEquals((short) 4, result.rating());
        assertEquals(customerId, result.revieweeId());
        // Customer has no BrigadeProfile, so no rating update
        verify(brigadeRepository, never()).save(any());
    }

    @Test
    void createReview_FailsIfOrderNotCompleted() {
        testOrder.setStatus(OrderStatus.ACTIVE);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> reviewService.createReview(customerId, new CreateReviewRequest(orderId, (short) 5, "")));
        assertEquals(ErrorCode.REVIEW_ORDER_NOT_COMPLETED, ex.getErrorCode());
    }

    @Test
    void createReview_FailsIfAlreadyReviewed() {
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(reviewRepository.existsByOrderIdAndReviewerId(orderId, customerId)).thenReturn(true);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> reviewService.createReview(customerId, new CreateReviewRequest(orderId, (short) 5, "")));
        assertEquals(ErrorCode.REVIEW_ALREADY_EXISTS, ex.getErrorCode());
    }

    @Test
    void createReview_FailsIfStranger() {
        UUID strangerId = UUID.randomUUID();
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(testOrder));
        when(reviewRepository.existsByOrderIdAndReviewerId(orderId, strangerId)).thenReturn(false);
        when(userRepository.findById(strangerId))
                .thenReturn(Optional.of(User.builder().build()));

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> reviewService.createReview(strangerId, new CreateReviewRequest(orderId, (short) 5, "")));
        assertEquals(ErrorCode.GENERAL_FORBIDDEN, ex.getErrorCode());
    }

    @Test
    void getReviewsForUser_Success() {
        Review r = Review.builder()
                .order(testOrder)
                .reviewer(customer)
                .reviewee(brigade)
                .rating((short) 5)
                .build();
        r.setId(UUID.randomUUID());
        Page<Review> page = new PageImpl<>(List.of(r));

        when(reviewRepository.findByRevieweeId(eq(brigadeId), any(PageRequest.class)))
                .thenReturn(page);

        PageResponse<ReviewDto> res = reviewService.getReviewsForUser(brigadeId, 0, 10);

        assertEquals(1, res.items().size());
        assertEquals((short) 5, res.items().get(0).rating());
    }
}
