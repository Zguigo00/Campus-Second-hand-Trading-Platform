package com.campus.trading.api.dto.order;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record ConfirmOrderRequest(
        @Positive(message = "自提点编号无效")
        Long pickupPointId,

        @Size(max = 100, message = "面交地点不能超过 100 字")
        String pickupLocation,

        @Size(max = 120, message = "面交时间备注不能超过 120 字")
        String meetupTimeNote
) {
}
