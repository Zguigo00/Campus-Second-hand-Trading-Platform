package com.campus.trading.api.dto.item;

import com.campus.trading.domain.item.ItemCondition;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record CreateItemRequest(
        @NotBlank @Size(min = 2, max = 120) String title,
        @NotBlank @Size(min = 5, max = 5000) String description,
        @NotNull @DecimalMin("0.01") BigDecimal price,
        @DecimalMin("0.01") BigDecimal originalPrice,
        @NotNull ItemCondition itemCondition,
        @NotNull Long categoryId,
        @NotNull Long collegeId,
        @NotNull Long pickupPointId,
        @NotNull @Min(1) @Max(99) Integer stock,
        @NotEmpty @Size(min = 1, max = 9) List<@NotBlank String> imageKeys,
        String turnstileToken
) { }
