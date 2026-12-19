package com.campus.trading.api.dto.auth;

import com.campus.trading.domain.user.UserEntity;

public record UserProfileResponse(
        Long id,
        String studentNo,
        String email,
        String nickname,
        String avatarKey,
        Long collegeId,
        String major,
        String grade,
        Long defaultPickupPointId,
        String role,
        Integer creditScore,
        Integer positiveReviews,
        Integer totalReviews
) {
    public static UserProfileResponse from(UserEntity u) {
        return new UserProfileResponse(
                u.getId(),
                u.getStudentNo(),
                u.getEmail(),
                u.getNickname(),
                u.getAvatarKey(),
                u.getCollegeId(),
                u.getMajor(),
                u.getGrade(),
                u.getDefaultPickupPointId(),
                u.getRole() != null ? u.getRole().name() : null,
                u.getCreditScore(),
                u.getPositiveReviews(),
                u.getTotalReviews()
        );
    }
}
