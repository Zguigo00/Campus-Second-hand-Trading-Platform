package com.campus.trading.api.dto.item;

import com.campus.trading.domain.item.ItemCondition;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record CreateItemRequest(
        @NotBlank @Size(min = 2, max = 120) String title,
        @Size(max = 5000) String description,
        @NotNull @DecimalMin("0.01") BigDecimal price,
        @DecimalMin("0.01") BigDecimal originalPrice,
        ItemCondition itemCondition,
        @NotNull Long categoryId,
        Long collegeId,
        Long pickupPointId,
        @Size(max = 100) String pickupLocation,
        @Min(1) @Max(99) Integer stock,
        @Size(max = 9) List<@NotBlank String> imageKeys,
        String turnstileToken
) { }
