package com.campus.trading.api.controller;

import com.campus.trading.api.advice.GlobalExceptionHandler;
import com.campus.trading.api.config.SecurityConfig;
import com.campus.trading.api.security.JwtAuthenticationFilter;
import com.campus.trading.common.idempotent.IdempotencyTokenService;
import com.campus.trading.common.idempotent.IdempotentAspect;
import com.campus.trading.common.ratelimit.RateLimitAspect;
import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.common.web.TraceIdFilter;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.order.OrderDetailData;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.order.OrderStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = OrderController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        GlobalExceptionHandler.class,
        TraceIdFilter.class,
        OrderControllerSecurityTest.JwtTestConfig.class
})
class OrderControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private IdempotencyTokenService idempotencyTokenService;

    @MockitoBean
    private AuthService authService;

    @Test
    void unauthenticatedRequestsToOrderEndpointsAreRejectedWith401() throws Exception {
        mockMvc.perform(post("/api/orders/idempotency-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40100));

        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40100));
    }

    @Test
    void authenticatedBuyerCanIssueIdempotencyTokenAndCreateOrder() throws Exception {
        when(authService.isAccessTokenValid(eq(20L), any())).thenReturn(true);
        when(idempotencyTokenService.issueToken(20L)).thenReturn("idem-tok-123");
        String token = jwtTokenProvider.generateAccessToken(20L, "STUDENT");

        mockMvc.perform(post("/api/orders/idempotency-token")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("idem-tok-123"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(600));

        OrderDetailData detail = new OrderDetailData(
                501L, "ORD20261219001", 100L, "机械键盘", null,
                20L, "买家", 100, 10L, "卖家", 100,
                1, new BigDecimal("120.00"), new BigDecimal("120.00"),
                OrderStatus.PENDING_CONFIRM, null, "图书馆南门", "图书馆南门", "明晚7点",
                LocalDateTime.now(OrderService.APP_ZONE).plusHours(24), null,
                null, null, null, null, null, LocalDateTime.now(OrderService.APP_ZONE)
        );
        when(orderService.placeOrder(eq(20L), any())).thenReturn(detail);

        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "idem-tok-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemId\":100,\"quantity\":1,\"pickupLocation\":\"图书馆南门\",\"meetupTimeNote\":\"明晚7点\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(501))
                .andExpect(jsonPath("$.data.status").value("PENDING_CONFIRM"))
                .andExpect(jsonPath("$.data.pickupLocation").value("图书馆南门"))
                .andExpect(jsonPath("$.data.verifyCode").doesNotExist());

        OrderDetailData completed = new OrderDetailData(
                501L, "ORD20261219001", 100L, "机械键盘", null,
                20L, "买家", 100, 10L, "卖家", 100,
                1, new BigDecimal("120.00"), new BigDecimal("120.00"),
                OrderStatus.COMPLETED, null, "图书馆南门", "图书馆南门", "明晚7点",
                LocalDateTime.now(OrderService.APP_ZONE).plusHours(24),
                LocalDateTime.now(OrderService.APP_ZONE).plusDays(7),
                null, null, null, LocalDateTime.now(OrderService.APP_ZONE), null,
                LocalDateTime.now(OrderService.APP_ZONE)
        );
        when(orderService.completeOrder(20L, 501L)).thenReturn(completed);

        mockMvc.perform(post("/api/orders/501/complete")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    }

    @Test
    void createOrderValidatesRequiredFields() throws Exception {
        when(authService.isAccessTokenValid(eq(20L), any())).thenReturn(true);
        String token = jwtTokenProvider.generateAccessToken(20L, "STUDENT");

        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "idem-tok-999")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemId\":null,\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    void invalidOrderStatusQueryReturns400AndRateLimitRunsBeforeIdempotentAspect() throws Exception {
        when(authService.isAccessTokenValid(eq(20L), any())).thenReturn(true);
        String token = jwtTokenProvider.generateAccessToken(20L, "STUDENT");

        mockMvc.perform(get("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .param("status", "NOT_A_VALID_STATUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));

        mockMvc.perform(get("/api/orders/abc")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40400));

        int rateLimitOrder = AnnotationAwareOrderComparator.INSTANCE.compare(RateLimitAspect.class, IdempotentAspect.class);
        assertThat(rateLimitOrder).isLessThan(0);
    }

    @TestConfiguration
    static class JwtTestConfig {
        @Bean
        JwtTokenProvider jwtTokenProvider() {
            JwtProperties props = new JwtProperties();
            props.setSecret("order-controller-test-secret-key-at-least-32-bytes");
            props.setAccessTtlSeconds(1800);
            return new JwtTokenProvider(props);
        }
    }
}
