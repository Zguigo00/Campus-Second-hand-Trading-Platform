package com.campus.trading.common.web;

import java.util.Optional;

@FunctionalInterface
public interface CurrentUserIdResolver {
    Optional<Long> resolveCurrentUserId();
}
