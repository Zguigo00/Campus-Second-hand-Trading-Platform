package com.campus.trading.api.audit;

import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.Result;
import com.campus.trading.domain.audit.AuditLogService;
import com.campus.trading.domain.user.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AdminAuditAspectTest {

    @Mock
    private AuditLogService auditLogService;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void recordsAuditLogAfterAdminMethodReturnsWithTargetParamAndCfIp() {
        AuthenticatedUser admin = new AuthenticatedUser(1L, UserRole.ADMIN);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(admin, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("CF-Connecting-IP", "203.0.113.10");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));

        DummyAdminTarget target = new DummyAdminTarget();
        AspectJProxyFactory factory = new AspectJProxyFactory(target);
        factory.addAspect(new AdminAuditAspect(auditLogService));
        DummyAdminTarget proxy = factory.getProxy();

        proxy.toggleCategory(42L, new DummyToggleReq(false));

        verify(auditLogService).record(
                eq(1L),
                eq("TOGGLE_CATEGORY"),
                eq("CATEGORY"),
                eq("42"),
                contains("enabled=false"),
                eq("203.0.113.10")
        );
    }

    @Test
    void extractsCreatedTargetIdFromResultDataWhenTargetIdParamOmitted() {
        AuthenticatedUser admin = new AuthenticatedUser(1L, UserRole.ADMIN);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(admin, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("127.0.0.1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));

        DummyAdminTarget target = new DummyAdminTarget();
        AspectJProxyFactory factory = new AspectJProxyFactory(target);
        factory.addAspect(new AdminAuditAspect(auditLogService));
        DummyAdminTarget proxy = factory.getProxy();

        proxy.createAnnouncement();

        verify(auditLogService).record(
                eq(1L),
                eq("CREATE_ANNOUNCEMENT"),
                eq("ANNOUNCEMENT"),
                eq("99"),
                eq("发布校内公告"),
                eq("127.0.0.1")
        );
    }

    static class DummyAdminTarget {
        @AdminAudit(action = "TOGGLE_CATEGORY", targetType = "CATEGORY", targetIdParam = "id", summary = "切换分类启用状态")
        public Result<Void> toggleCategory(Long id, DummyToggleReq req) {
            return Result.ok();
        }

        @AdminAudit(action = "CREATE_ANNOUNCEMENT", targetType = "ANNOUNCEMENT", summary = "发布校内公告")
        public Result<DummyCreated> createAnnouncement() {
            return Result.ok(new DummyCreated(99L));
        }
    }

    public record DummyToggleReq(Boolean enabled) {
    }

    public record DummyCreated(Long id) {
    }
}
