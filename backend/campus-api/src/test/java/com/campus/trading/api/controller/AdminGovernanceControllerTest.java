package com.campus.trading.api.controller;

import com.campus.trading.api.advice.GlobalExceptionHandler;
import com.campus.trading.api.config.SecurityConfig;
import com.campus.trading.api.security.JwtAuthenticationFilter;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.common.web.TraceIdFilter;
import com.campus.trading.domain.audit.AuditLogData;
import com.campus.trading.domain.audit.AuditLogService;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.reference.AnnouncementEntity;
import com.campus.trading.domain.reference.GovernanceReferenceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AdminGovernanceController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        GlobalExceptionHandler.class,
        TraceIdFilter.class,
        AdminGovernanceControllerTest.JwtTestConfig.class
})
class AdminGovernanceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private GovernanceReferenceService governanceReferenceService;

    @MockitoBean
    private AuditLogService auditLogService;

    @Test
    void studentGets403OnAdminEndpointsWhileAdminCanReadAuditLogsAndCreateAnnouncement() throws Exception {
        when(authService.isAccessTokenValid(eq(20L), any())).thenReturn(true);
        when(authService.isAccessTokenValid(eq(1L), any())).thenReturn(true);
        String studentToken = jwtTokenProvider.generateAccessToken(20L, "STUDENT");
        String adminToken = jwtTokenProvider.generateAccessToken(1L, "ADMIN");

        mockMvc.perform(get("/api/admin/audit-logs")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());

        AuditLogData log = new AuditLogData(
                1L, 1L, "管理员", "BAN_USER", "USER", "20", "违规封禁", "127.0.0.1", LocalDateTime.now()
        );
        when(auditLogService.listLogs(any(), any(), anyInt(), anyInt()))
                .thenReturn(new PageResult<>(List.of(log), 1L, 1, 20));

        mockMvc.perform(get("/api/admin/audit-logs")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].action").value("BAN_USER"));

        AnnouncementEntity ann = new AnnouncementEntity();
        ann.setId(5L);
        ann.setTitle("期末面交安全提醒");
        ann.setContent("请尽量选择图书馆南门自提点当面验货");
        ann.setPinned(true);
        ann.setPublished(true);
        when(governanceReferenceService.createAnnouncement(eq(1L), anyString(), anyString(), anyBoolean(), anyBoolean()))
                .thenReturn(ann);

        mockMvc.perform(post("/api/admin/announcements")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"期末面交安全提醒\",\"content\":\"请尽量选择图书馆南门自提点当面验货\",\"pinned\":true,\"published\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(5));
    }

    @TestConfiguration
    static class JwtTestConfig {
        @Bean
        JwtTokenProvider jwtTokenProvider() {
            JwtProperties props = new JwtProperties();
            props.setSecret("admin-gov-controller-test-secret-key-at-least-32-bytes");
            props.setAccessTtlSeconds(1800);
            return new JwtTokenProvider(props);
        }
    }
}
