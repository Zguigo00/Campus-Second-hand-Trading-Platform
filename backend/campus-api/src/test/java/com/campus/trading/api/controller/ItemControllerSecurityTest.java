package com.campus.trading.api.controller;

import com.campus.trading.api.advice.GlobalExceptionHandler;
import com.campus.trading.api.config.SecurityConfig;
import com.campus.trading.api.security.JwtAuthenticationFilter;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.common.web.TraceIdFilter;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.auth.TurnstileVerifier;
import com.campus.trading.domain.item.ItemCondition;
import com.campus.trading.domain.item.ItemDetailData;
import com.campus.trading.domain.item.ItemQueryService;
import com.campus.trading.domain.item.ItemService;
import com.campus.trading.domain.item.ItemStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ItemController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        GlobalExceptionHandler.class,
        TraceIdFilter.class,
        ItemControllerSecurityTest.JwtTestConfig.class
})
class ItemControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private ItemService itemService;

    @MockitoBean
    private ItemQueryService itemQueryService;

    @MockitoBean
    private TurnstileVerifier turnstileVerifier;

    @Test
    void missingOrHiddenItemReturns404() throws Exception {
        when(itemQueryService.getItemDetail(eq(999L), eq(null), eq(false)))
                .thenThrow(new BusinessException(ErrorCode.NOT_FOUND, "Item not found"));

        mockMvc.perform(get("/api/items/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ErrorCode.NOT_FOUND.getCode()));
    }

    @Test
    void publicSearchHotAndDetailAreAccessibleWithoutAuth() throws Exception {
        when(itemQueryService.searchItems(any())).thenReturn(new PageResult<>(List.of(), 0, 1, 12));
        when(itemQueryService.listHotItems(8)).thenReturn(List.of());
        when(itemQueryService.getItemDetail(eq(10L), eq(null), eq(false))).thenReturn(
                new ItemDetailData(10L, 1L, "同学A", 100, 1L, 1L, 1L, "图书馆南门", "高数", "书",
                        new BigDecimal("19.90"), null, ItemCondition.GOOD, ItemStatus.ON_SALE,
                        1, 0, 5L, List.of("items/1/a.jpg"), List.of("https://img.example.com/items/1/a.jpg"),
                        LocalDateTime.now(), LocalDateTime.now())
        );

        mockMvc.perform(get("/api/items")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/items/hot")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/items/10")).andExpect(status().isOk()).andExpect(jsonPath("$.data.title").value("高数"));
    }

    @Test
    void myItemsAndCreateRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/items/mine"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED.getCode()));

        mockMvc.perform(post("/api/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED.getCode()));
    }

    @Test
    void createAcceptsMinimalPayloadWithOptionalFieldsOmitted() throws Exception {
        when(authService.isAccessTokenValid(eq(10L), any())).thenReturn(true);
        String token = jwtTokenProvider.generateAccessToken(10L, "STUDENT");
        when(itemService.createItem(eq(10L), any())).thenReturn(
                new ItemDetailData(11L, 10L, "同学A", 100, 2L, null, null, "东区宿舍楼下", "二手台灯", "",
                        new BigDecimal("15.00"), null, ItemCondition.LIKE_NEW, ItemStatus.ON_SALE,
                        1, 0, 0L, List.of(), List.of(),
                        LocalDateTime.now(), LocalDateTime.now())
        );

        mockMvc.perform(post("/api/items")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"二手台灯\",\"price\":15.00,\"categoryId\":2,\"pickupLocation\":\"东区宿舍楼下\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(11))
                .andExpect(jsonPath("$.data.title").value("二手台灯"))
                .andExpect(jsonPath("$.data.pickupLocation").value("东区宿舍楼下"));
    }

    @TestConfiguration
    static class JwtTestConfig {
        @Bean
        JwtTokenProvider jwtTokenProvider() {
            JwtProperties props = new JwtProperties();
            props.setSecret("item-controller-test-secret-key-at-least-32-bytes");
            props.setAccessTtlSeconds(1800);
            return new JwtTokenProvider(props);
        }
    }
}
