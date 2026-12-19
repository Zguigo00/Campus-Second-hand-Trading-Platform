package com.campus.trading.domain.governance;

import com.campus.trading.domain.user.UserRole;
import com.campus.trading.domain.user.UserStatus;

import java.time.LocalDateTime;

public record AdminUserSummaryData(
        Long id,
        String studentNo,
        String email,
        String nickname,
        UserRole role,
        UserStatus status,
        int creditScore,
        int positiveReviews,
        int totalReviews,
        LocalDateTime createdAt
) {
}
