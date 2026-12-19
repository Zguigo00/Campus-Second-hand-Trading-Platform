package com.campus.trading.api.controller;

import com.campus.trading.api.advice.GlobalExceptionHandler;
import com.campus.trading.api.config.SecurityConfig;
import com.campus.trading.api.security.JwtAuthenticationFilter;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.common.web.TraceIdFilter;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.review.OrderReviewData;
import com.campus.trading.domain.review.ReviewService;
import com.campus.trading.domain.review.UserReputationData;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ReviewController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        GlobalExceptionHandler.class,
        TraceIdFilter.class,
        ReviewControllerTest.JwtTestConfig.class
})
class ReviewControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private ReviewService reviewService;

    @Test
    void userReputationEndpointIsPublicWhileOrderReviewEndpointsRequireAuth() throws Exception {
        OrderReviewData review = new OrderReviewData(
                1L, 500L, 20L, "买家小明", 10L, "卖家学长",
                5, "交易愉快", LocalDateTime.now(OrderService.APP_ZONE)
        );
        when(reviewService.getUserReputation(10L, 1, 10))
                .thenReturn(new UserReputationData(10L, "卖家学长", 102, 1, 1, 100.0, new PageResult<>(List.of(review), 1L, 1, 10)));

        mockMvc.perform(get("/api/users/10/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.creditScore").value(102))
                .andExpect(jsonPath("$.data.positiveRate").value(100.0));

        mockMvc.perform(post("/api/orders/500/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"comment\":\"好评\"}"))
                .andExpect(status().isUnauthorized());

        when(authService.isAccessTokenValid(eq(20L), any())).thenReturn(true);
        String token = jwtTokenProvider.generateAccessToken(20L, "STUDENT");
        when(reviewService.createReview(20L, 500L, 5, "交易愉快")).thenReturn(review);

        mockMvc.perform(post("/api/orders/500/reviews")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"comment\":\"交易愉快\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rating").value(5));
    }

    @TestConfiguration
    static class JwtTestConfig {
        @Bean
        JwtTokenProvider jwtTokenProvider() {
            JwtProperties props = new JwtProperties();
            props.setSecret("review-controller-test-secret-key-at-least-32-bytes");
            props.setAccessTtlSeconds(1800);
            return new JwtTokenProvider(props);
        }
    }
}
