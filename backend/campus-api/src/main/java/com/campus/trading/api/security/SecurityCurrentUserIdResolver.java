package com.campus.trading.api.security;

import com.campus.trading.common.web.CurrentUserIdResolver;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class SecurityCurrentUserIdResolver implements CurrentUserIdResolver {

    @Override
    public Optional<Long> resolveCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user) {
            return Optional.ofNullable(user.userId());
        }
        return Optional.empty();
    }
}
