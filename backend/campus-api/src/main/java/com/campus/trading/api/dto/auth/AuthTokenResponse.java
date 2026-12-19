package com.campus.trading.api.dto.auth;

import com.campus.trading.domain.auth.AuthService;

public record AuthTokenResponse(
        String accessToken,
        String refreshToken,
        long expiresInSeconds,
        UserProfileResponse user
) {
    public static AuthTokenResponse from(AuthService.AuthTokens tokens) {
        return new AuthTokenResponse(
                tokens.accessToken(),
                tokens.refreshToken(),
                tokens.expiresInSeconds(),
                UserProfileResponse.from(tokens.user())
        );
    }
}
