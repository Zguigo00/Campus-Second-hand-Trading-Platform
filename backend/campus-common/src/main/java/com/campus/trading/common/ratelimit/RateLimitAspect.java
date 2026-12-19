package com.campus.trading.common.ratelimit;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.web.CurrentUserIdResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.UUID;

@Aspect
@Order(10)
@Component
public class RateLimitAspect {

    private final StringRedisTemplate stateRedisTemplate;
    private final CurrentUserIdResolver userIdResolver;
    private final DefaultRedisScript<Long> rateLimitScript;

    public RateLimitAspect(
            @Qualifier("stateRedisTemplate") StringRedisTemplate stateRedisTemplate,
            CurrentUserIdResolver userIdResolver
    ) {
        this.stateRedisTemplate = stateRedisTemplate;
        this.userIdResolver = userIdResolver;
        this.rateLimitScript = new DefaultRedisScript<>();
        this.rateLimitScript.setLocation(new ClassPathResource("lua/sliding_window_rate_limit.lua"));
        this.rateLimitScript.setResultType(Long.class);
    }

    @Around("@annotation(rateLimit)")
    public Object around(ProceedingJoinPoint joinPoint, RateLimit rateLimit) throws Throwable {
        String subject = resolveSubject(rateLimit.keyType());
        String key = "rl:" + rateLimit.prefix() + ":" + subject;
        long nowMs = System.currentTimeMillis();
        long windowMs = rateLimit.windowSeconds() * 1000L;
        String member = nowMs + "-" + UUID.randomUUID();

        Long allowed = stateRedisTemplate.execute(
                rateLimitScript,
                List.of(key),
                String.valueOf(nowMs),
                String.valueOf(windowMs),
                String.valueOf(rateLimit.maxRequests()),
                member
        );

        if (allowed == null || allowed == 0L) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Too many requests, please try again later");
        }
        return joinPoint.proceed();
    }

    private String resolveSubject(RateLimitKeyType keyType) {
        if (keyType == RateLimitKeyType.USER) {
            return userIdResolver.resolveCurrentUserId()
                    .map(id -> "u:" + id)
                    .orElseGet(() -> "ip:" + resolveClientIp());
        }
        return "ip:" + resolveClientIp();
    }

    private String resolveClientIp() {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            return "unknown";
        }
        HttpServletRequest request = attrs.getRequest();
        String cfIp = request.getHeader("CF-Connecting-IP");
        if (cfIp != null && !cfIp.isBlank()) {
            return cfIp.trim();
        }
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
