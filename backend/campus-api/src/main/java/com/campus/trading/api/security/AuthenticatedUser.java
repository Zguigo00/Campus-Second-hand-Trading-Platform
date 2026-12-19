package com.campus.trading.api.security;

import com.campus.trading.domain.user.UserRole;

public record AuthenticatedUser(Long userId, UserRole role) {
}
