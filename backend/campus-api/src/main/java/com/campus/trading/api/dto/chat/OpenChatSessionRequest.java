package com.campus.trading.api.dto.chat;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record OpenChatSessionRequest(
        @NotNull(message = "商品编号不能为空")
        @Positive(message = "商品编号无效")
        Long itemId
) {
}
