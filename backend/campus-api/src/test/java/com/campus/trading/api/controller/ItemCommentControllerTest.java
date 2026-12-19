package com.campus.trading.api.controller;

import com.campus.trading.api.advice.GlobalExceptionHandler;
import com.campus.trading.api.config.SecurityConfig;
import com.campus.trading.api.security.JwtAuthenticationFilter;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.common.web.TraceIdFilter;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.comment.ItemCommentData;
import com.campus.trading.domain.comment.ItemCommentService;
import com.campus.trading.domain.order.OrderService;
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

@WebMvcTest(controllers = ItemCommentController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        GlobalExceptionHandler.class,
        TraceIdFilter.class,
        ItemCommentControllerTest.JwtTestConfig.class
})
class ItemCommentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private ItemCommentService commentService;

    @Test
    void listingItemCommentsIsPublicWhilePostingRequiresAuthentication() throws Exception {
        ItemCommentData c = new ItemCommentData(
                1L, 100L, 20L, "同学A", false, null, null, null,
                "支持自提吗？", LocalDateTime.now(OrderService.APP_ZONE), List.of()
        );
        when(commentService.listComments(100L, 1, 10))
                .thenReturn(new PageResult<>(List.of(c), 1L, 1, 10));

        mockMvc.perform(get("/api/items/100/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].content").value("支持自提吗？"));

        mockMvc.perform(post("/api/items/100/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"匿名留言\"}"))
                .andExpect(status().isUnauthorized());

        when(authService.isAccessTokenValid(eq(20L), any())).thenReturn(true);
        String token = jwtTokenProvider.generateAccessToken(20L, "STUDENT");
        when(commentService.createComment(20L, 100L, null, "请问还在吗")).thenReturn(c);

        mockMvc.perform(post("/api/items/100/comments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"请问还在吗\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1));
    }

    @TestConfiguration
    static class JwtTestConfig {
        @Bean
        JwtTokenProvider jwtTokenProvider() {
            JwtProperties props = new JwtProperties();
            props.setSecret("comment-controller-test-secret-key-at-least-32-bytes");
            props.setAccessTtlSeconds(1800);
            return new JwtTokenProvider(props);
        }
    }
}
