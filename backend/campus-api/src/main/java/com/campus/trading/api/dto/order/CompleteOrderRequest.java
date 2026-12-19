package com.campus.trading.api.dto.order;

import jakarta.validation.constraints.Size;

public record CompleteOrderRequest(
        @Size(max = 12, message = "核销码长度无效")
        String verifyCode
) {
}
