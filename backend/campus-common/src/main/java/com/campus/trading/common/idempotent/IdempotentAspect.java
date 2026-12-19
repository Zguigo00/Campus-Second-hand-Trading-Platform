package com.campus.trading.common.idempotent;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.web.CurrentUserIdResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Aspect
@Order(20)
@Component
public class IdempotentAspect {

    private final IdempotencyTokenService tokenService;
    private final CurrentUserIdResolver userIdResolver;

    public IdempotentAspect(IdempotencyTokenService tokenService, CurrentUserIdResolver userIdResolver) {
        this.tokenService = tokenService;
        this.userIdResolver = userIdResolver;
    }

    @Around("@annotation(idempotent)")
    public Object around(ProceedingJoinPoint joinPoint, Idempotent idempotent) throws Throwable {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Missing request context");
        }
        HttpServletRequest request = attrs.getRequest();
        String key = request.getHeader(idempotent.headerName());
        if (key == null || key.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Missing " + idempotent.headerName() + " header");
        }
        Long userId = userIdResolver.resolveCurrentUserId()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED, "Authentication required"));

        if (!tokenService.consumeToken(key.trim(), userId)) {
            throw new BusinessException(ErrorCode.IDEMPOTENT_REPLAY, "Duplicate or invalid idempotency key");
        }
        return joinPoint.proceed();
    }
}
