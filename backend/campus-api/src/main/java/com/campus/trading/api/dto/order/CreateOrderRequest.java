package com.campus.trading.api.dto.order;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateOrderRequest(
        @NotNull(message = "商品编号不能为空")
        @Positive(message = "商品编号无效")
        Long itemId,

        @Min(value = 1, message = "购买数量至少为 1")
        @Max(value = 99, message = "单次购买数量不能超过 99")
        Integer quantity,

        @Positive(message = "自提点编号无效")
        Long pickupPointId,

        @Size(max = 100, message = "面交地点不能超过 100 字")
        String pickupLocation,

        @Size(max = 120, message = "面交时间备注不能超过 120 字")
        String meetupTimeNote
) {
    public int resolvedQuantity() {
        return quantity != null ? quantity : 1;
    }
}
