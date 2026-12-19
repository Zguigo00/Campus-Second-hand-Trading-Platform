package com.campus.trading.api.controller;

import com.campus.trading.api.dto.review.CreateReviewRequest;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.Result;
import com.campus.trading.common.ratelimit.RateLimit;
import com.campus.trading.common.ratelimit.RateLimitKeyType;
import com.campus.trading.domain.review.OrderReviewData;
import com.campus.trading.domain.review.ReviewService;
import com.campus.trading.domain.review.UserReputationData;
import com.campus.trading.domain.user.UserRole;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @PostMapping("/api/orders/{orderId:\\d+}/reviews")
    @RateLimit(prefix = "review:create", keyType = RateLimitKeyType.USER, windowSeconds = 60, maxRequests = 10)
    public Result<OrderReviewData> createReview(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("orderId") Long orderId,
            @Valid @RequestBody CreateReviewRequest request
    ) {
        return Result.ok(reviewService.createReview(
                principal.userId(),
                orderId,
                request.rating(),
                request.comment()
        ));
    }

    @GetMapping("/api/orders/{orderId:\\d+}/reviews")
    public Result<List<OrderReviewData>> listOrderReviews(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("orderId") Long orderId
    ) {
        return Result.ok(reviewService.listOrderReviews(
                principal.userId(),
                principal.role() == UserRole.ADMIN,
                orderId
        ));
    }

    @GetMapping("/api/users/{userId:\\d+}/reviews")
    public Result<UserReputationData> getUserReputation(
            @PathVariable("userId") Long userId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "10") int size
    ) {
        return Result.ok(reviewService.getUserReputation(userId, page, size));
    }
}
