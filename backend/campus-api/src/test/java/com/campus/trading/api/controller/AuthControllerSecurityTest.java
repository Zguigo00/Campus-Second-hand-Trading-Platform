package com.campus.trading.api.controller;

import com.campus.trading.api.advice.GlobalExceptionHandler;
import com.campus.trading.api.config.SecurityConfig;
import com.campus.trading.api.security.JwtAuthenticationFilter;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.common.web.TraceIdFilter;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserRole;
import com.campus.trading.domain.user.UserStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {HealthController.class, UserController.class})
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        GlobalExceptionHandler.class,
        TraceIdFilter.class,
        AuthControllerSecurityTest.JwtTestConfig.class
})
class AuthControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private AuthService authService;

    @Test
    void unauthenticatedRequestToProtectedEndpointReturns401Json() throws Exception {
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED.getCode()));
    }

    @Test
    void authenticatedRequestWithValidJwtSucceeds() throws Exception {
        UserEntity user = new UserEntity();
        user.setId(77L);
        user.setStudentNo("20260077");
        user.setEmail("u77@campus.edu.cn");
        user.setNickname("小李");
        user.setRole(UserRole.STUDENT);
        user.setStatus(UserStatus.ACTIVE);
        user.setCreditScore(100);

        when(authService.isAccessTokenValid(eq(77L), any())).thenReturn(true);
        when(authService.getActiveUser(77L)).thenReturn(user);

        String token = jwtTokenProvider.generateAccessToken(77L, "STUDENT");

        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.studentNo").value("20260077"));
    }

    @Test
    void revokedTokenReturns401Json() throws Exception {
        when(authService.isAccessTokenValid(eq(77L), any())).thenReturn(false);
        String token = jwtTokenProvider.generateAccessToken(77L, "STUDENT");

        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED.getCode()));
    }

    @TestConfiguration
    static class JwtTestConfig {
        @Bean
        JwtTokenProvider jwtTokenProvider() {
            JwtProperties props = new JwtProperties();
            props.setSecret("security-slice-test-secret-key-at-least-32-bytes");
            props.setAccessTtlSeconds(1800);
            return new JwtTokenProvider(props);
        }
    }
}
