package com.campus.trading.domain.review;

import java.time.LocalDateTime;

public record OrderReviewData(
        Long id,
        Long orderId,
        Long reviewerId,
        String reviewerNickname,
        Long revieweeId,
        String revieweeNickname,
        int rating,
        String comment,
        LocalDateTime createdAt
) {
}
