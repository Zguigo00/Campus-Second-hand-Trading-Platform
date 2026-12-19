package com.campus.trading.domain.review;

import com.campus.trading.common.api.PageResult;

public record UserReputationData(
        Long userId,
        String nickname,
        int creditScore,
        int positiveReviews,
        int totalReviews,
        double positiveRate,
        PageResult<OrderReviewData> reviews
) {
}
