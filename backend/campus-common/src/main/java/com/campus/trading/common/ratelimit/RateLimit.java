package com.campus.trading.common.ratelimit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {
    String prefix();
    RateLimitKeyType keyType() default RateLimitKeyType.IP;
    int windowSeconds() default 60;
    int maxRequests() default 30;
}
