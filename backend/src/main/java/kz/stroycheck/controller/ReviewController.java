package kz.stroycheck.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import kz.stroycheck.dto.ApiResponse;
import kz.stroycheck.dto.CreateReviewRequest;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.ReviewDto;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.ReviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for order reviews.
 */
@RestController
@RequestMapping("/api/v1/reviews")
@RequiredArgsConstructor
@Tag(name = "Reviews", description = "Reviews after order completion")
public class ReviewController {

    private final ReviewService reviewService;
    private final SecurityUtils securityUtils;

    @PostMapping
    @Operation(summary = "Leave a review for a completed order")
    public ResponseEntity<ApiResponse<ReviewDto>> createReview(@Valid @RequestBody CreateReviewRequest request) {
        ReviewDto review = reviewService.createReview(securityUtils.getCurrentUserId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(review, "Review successfully saved"));
    }

    @GetMapping("/user/{userId}")
    @Operation(summary = "Get user/brigade reviews")
    public ResponseEntity<ApiResponse<PageResponse<ReviewDto>>> getUserReviews(
            @PathVariable UUID userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageResponse<ReviewDto> response = reviewService.getReviewsForUser(userId, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }
}
