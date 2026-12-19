package com.campus.trading.api.controller;

import com.campus.trading.api.advice.GlobalExceptionHandler;
import com.campus.trading.api.config.SecurityConfig;
import com.campus.trading.api.security.JwtAuthenticationFilter;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.common.web.TraceIdFilter;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.media.MediaUploadService;
import com.campus.trading.domain.storage.PresignedUploadResult;
import com.campus.trading.domain.storage.StorageBucketType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = MediaController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        GlobalExceptionHandler.class,
        TraceIdFilter.class,
        MediaControllerTest.JwtTestConfig.class
})
class MediaControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private MediaUploadService mediaUploadService;

    @Test
    void unauthenticatedPresignRequestReturns401() throws Exception {
        mockMvc.perform(post("/api/media/presign-upload")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bucketType\":\"PUBLIC_ITEMS\",\"contentType\":\"image/png\",\"contentLength\":1024}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED.getCode()));
    }

    @Test
    void authenticatedPresignRequestReturnsUploadUrlAndKey() throws Exception {
        when(authService.isAccessTokenValid(eq(21L), any())).thenReturn(true);
        when(mediaUploadService.requestUpload(21L, StorageBucketType.PUBLIC_ITEMS, "image/jpeg", 4096L))
                .thenReturn(new PresignedUploadResult(
                        "items/21/202612/k.jpg",
                        "https://r2.example.com/signed-put",
                        "https://img.example.com/items/21/202612/k.jpg",
                        "image/jpeg",
                        300L
                ));

        String token = jwtTokenProvider.generateAccessToken(21L, "STUDENT");

        mockMvc.perform(post("/api/media/presign-upload")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bucketType\":\"PUBLIC_ITEMS\",\"contentType\":\"image/jpeg\",\"contentLength\":4096}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.objectKey").value("items/21/202612/k.jpg"))
                .andExpect(jsonPath("$.data.uploadUrl").value("https://r2.example.com/signed-put"));
    }

    @TestConfiguration
    static class JwtTestConfig {
        @Bean
        JwtTokenProvider jwtTokenProvider() {
            JwtProperties props = new JwtProperties();
            props.setSecret("media-controller-test-secret-key-at-least-32-bytes");
            props.setAccessTtlSeconds(1800);
            return new JwtTokenProvider(props);
        }
    }
}
