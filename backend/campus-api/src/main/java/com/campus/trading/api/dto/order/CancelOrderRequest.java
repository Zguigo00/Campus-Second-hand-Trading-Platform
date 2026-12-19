package com.campus.trading.api.dto.order;

import jakarta.validation.constraints.Size;

public record CancelOrderRequest(
        @Size(max = 255, message = "取消原因不能超过 255 字")
        String reason
) {
}
