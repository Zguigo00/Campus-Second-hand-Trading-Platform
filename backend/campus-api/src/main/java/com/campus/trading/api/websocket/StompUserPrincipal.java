package com.campus.trading.api.websocket;

import com.campus.trading.domain.user.UserRole;

import java.security.Principal;

public record StompUserPrincipal(Long userId, UserRole role) implements Principal {

    @Override
    public String getName() {
        return String.valueOf(userId);
    }
}
