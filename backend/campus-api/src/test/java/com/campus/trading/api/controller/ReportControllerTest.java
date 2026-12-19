package com.campus.trading.api.controller;

import com.campus.trading.api.advice.GlobalExceptionHandler;
import com.campus.trading.api.config.SecurityConfig;
import com.campus.trading.api.security.JwtAuthenticationFilter;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.common.web.TraceIdFilter;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.report.ReportData;
import com.campus.trading.domain.report.ReportService;
import com.campus.trading.domain.report.ReportStatus;
import com.campus.trading.domain.report.ReportTargetType;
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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {ReportController.class, AdminReportController.class})
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        GlobalExceptionHandler.class,
        TraceIdFilter.class,
        ReportControllerTest.JwtTestConfig.class
})
class ReportControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private ReportService reportService;

    @Test
    void studentCanSubmitReportWhileAdminReportQueueRequiresAdminRole() throws Exception {
        when(authService.isAccessTokenValid(eq(20L), any())).thenReturn(true);
        when(authService.isAccessTokenValid(eq(1L), any())).thenReturn(true);
        String studentToken = jwtTokenProvider.generateAccessToken(20L, "STUDENT");
        String adminToken = jwtTokenProvider.generateAccessToken(1L, "ADMIN");

        ReportData data = new ReportData(
                10L, 20L, "学生A", ReportTargetType.ITEM, 100L, "二手耳机", 10L,
                "虚假信息", "详情", List.of("https://r2.local/signed"), ReportStatus.PENDING,
                null, null, null, LocalDateTime.now()
        );
        when(reportService.submitReport(eq(20L), any(), any())).thenReturn(data);

        mockMvc.perform(post("/api/reports")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetType\":\"ITEM\",\"targetId\":100,\"reason\":\"虚假信息\",\"detail\":\"详情\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(10));

        mockMvc.perform(get("/api/admin/reports")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());

        when(reportService.listAdminReports(any(), anyInt(), anyInt()))
                .thenReturn(new PageResult<>(List.of(data), 1L, 1, 20));

        mockMvc.perform(get("/api/admin/reports")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].evidenceUrls[0]").value("https://r2.local/signed"));
    }

    @TestConfiguration
    static class JwtTestConfig {
        @Bean
        JwtTokenProvider jwtTokenProvider() {
            JwtProperties props = new JwtProperties();
            props.setSecret("report-controller-test-secret-key-at-least-32-bytes");
            props.setAccessTtlSeconds(1800);
            return new JwtTokenProvider(props);
        }
    }
}
