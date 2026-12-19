package com.campus.trading.api.websocket;

import com.campus.trading.domain.user.UserRole;

import java.security.Principal;
import java.time.Instant;

public record StompUserPrincipal(Long userId, UserRole role, Instant issuedAt) implements Principal {

    @Override
    public String getName() {
        return String.valueOf(userId);
    }
}
