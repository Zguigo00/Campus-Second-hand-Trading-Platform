package com.campus.trading.api.audit;

import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.Result;
import com.campus.trading.domain.audit.AuditLogService;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;

@Aspect
@Component
public class AdminAuditAspect {

    private static final Logger log = LoggerFactory.getLogger(AdminAuditAspect.class);

    private final AuditLogService auditLogService;

    public AdminAuditAspect(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @AfterReturning(pointcut = "@annotation(adminAudit)", returning = "retVal")
    public void afterAdminAction(JoinPoint joinPoint, AdminAudit adminAudit, Object retVal) {
        try {
            Long operatorId = resolveOperatorId();
            if (operatorId == null) {
                return;
            }
            String targetId = resolveTargetId(joinPoint, adminAudit, retVal);
            String clientIp = resolveClientIp();
            String summary = adminAudit.summary().isBlank()
                    ? adminAudit.action() + " " + adminAudit.targetType() + "#" + targetId
                    : adminAudit.summary();
            auditLogService.record(
                    operatorId,
                    adminAudit.action(),
                    adminAudit.targetType(),
                    targetId,
                    summary,
                    clientIp
            );
        } catch (Exception ex) {
            log.warn("Failed to persist admin audit log for {}: {}", adminAudit.action(), ex.getMessage());
        }
    }

    private Long resolveOperatorId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        return null;
    }

    private String resolveTargetId(JoinPoint joinPoint, AdminAudit adminAudit, Object retVal) {
        String paramName = adminAudit.targetIdParam();
        if (paramName != null && !paramName.isBlank() && joinPoint.getSignature() instanceof MethodSignature sig) {
            String[] paramNames = sig.getParameterNames();
            Object[] args = joinPoint.getArgs();
            if (paramNames != null) {
                for (int i = 0; i < paramNames.length && i < args.length; i++) {
                    if (paramName.equals(paramNames[i]) && args[i] != null) {
                        return String.valueOf(args[i]);
                    }
                }
            }
        }
        Object payload = retVal instanceof Result<?> r ? r.data() : retVal;
        if (payload != null) {
            String extracted = extractIdProperty(payload);
            if (extracted != null) {
                return extracted;
            }
        }
        return "N/A";
    }

    private String extractIdProperty(Object payload) {
        for (String methodName : new String[]{"getId", "id", "userId"}) {
            try {
                Method m = payload.getClass().getMethod(methodName);
                Object val = m.invoke(payload);
                if (val != null) {
                    return String.valueOf(val);
                }
            } catch (Exception ignored) {
                // Try next accessor
            }
        }
        return null;
    }

    private String resolveClientIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest req = attrs.getRequest();
            String cfIp = req.getHeader("CF-Connecting-IP");
            if (cfIp != null && !cfIp.isBlank()) {
                return cfIp.trim();
            }
            String xff = req.getHeader("X-Forwarded-For");
            if (xff != null && !xff.isBlank()) {
                return xff.split(",")[0].trim();
            }
            return req.getRemoteAddr();
        }
        return null;
    }
}
