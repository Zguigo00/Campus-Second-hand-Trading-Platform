package com.campus.trading.api.audit;

import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.Result;
import com.campus.trading.common.text.TextTruncator;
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
import java.util.ArrayList;
import java.util.List;

@Aspect
@Component
public class AdminAuditAspect {

    private static final Logger log = LoggerFactory.getLogger(AdminAuditAspect.class);
    private static final List<String> SAFE_AUDIT_FIELDS = List.of(
            "action", "enabled", "faultUserId", "reason", "resolutionNote",
            "code", "name", "title", "pinned", "published",
            "offShelvedItems", "cancelledOrders"
    );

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
            String baseSummary = adminAudit.summary().isBlank()
                    ? adminAudit.action() + " " + adminAudit.targetType() + "#" + targetId
                    : adminAudit.summary();
            String summary = enrichSummary(baseSummary, joinPoint.getArgs(), retVal);
            auditLogService.record(
                    operatorId,
                    adminAudit.action(),
                    adminAudit.targetType(),
                    targetId,
                    summary,
                    clientIp
            );
        } catch (Exception ex) {
            log.error("Failed to persist admin audit log for {}: {}", adminAudit.action(), ex.getMessage());
        }
    }

    private String enrichSummary(String baseSummary, Object[] args, Object retVal) {
        List<String> details = new ArrayList<>();
        if (args != null) {
            for (Object arg : args) {
                if (arg == null || arg instanceof AuthenticatedUser || arg instanceof HttpServletRequest
                        || arg instanceof Number || arg instanceof String || arg instanceof Boolean) {
                    continue;
                }
                collectSafeFields(arg, details);
            }
        }
        Object payload = retVal instanceof Result<?> r ? r.data() : retVal;
        if (payload != null && !(payload instanceof Number) && !(payload instanceof String)) {
            collectSafeFields(payload, details);
        }
        if (details.isEmpty()) {
            return TextTruncator.truncate(baseSummary, 500);
        }
        return TextTruncator.truncate(baseSummary + " [" + String.join(", ", details) + "]", 500);
    }

    private void collectSafeFields(Object target, List<String> details) {
        for (String field : SAFE_AUDIT_FIELDS) {
            Object value = invokeAccessor(target, field);
            if (value != null) {
                String text = TextTruncator.truncate(String.valueOf(value).trim(), 80);
                if (!text.isEmpty()) {
                    String entry = field + "=" + text;
                    if (!details.contains(entry)) {
                        details.add(entry);
                    }
                }
            }
        }
    }

    private Object invokeAccessor(Object target, String field) {
        for (String name : new String[]{field, "get" + Character.toUpperCase(field.charAt(0)) + field.substring(1)}) {
            try {
                Method m = target.getClass().getMethod(name);
                if (m.getParameterCount() == 0) {
                    return m.invoke(target);
                }
            } catch (Exception ignored) {
                // Accessor absent on this type
            }
        }
        return null;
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
