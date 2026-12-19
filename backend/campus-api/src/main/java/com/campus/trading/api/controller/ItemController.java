package com.campus.trading.api.controller;

import com.campus.trading.api.dto.item.CreateItemRequest;
import com.campus.trading.api.dto.item.UpdateItemRequest;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.api.Result;
import com.campus.trading.common.ratelimit.RateLimit;
import com.campus.trading.common.ratelimit.RateLimitKeyType;
import com.campus.trading.domain.item.ItemDetailData;
import com.campus.trading.domain.item.ItemService;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.item.ItemSummaryData;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/items")
public class ItemController {

    private final ItemService itemService;

    public ItemController(ItemService itemService) {
        this.itemService = itemService;
    }

    @PostMapping
    @RateLimit(prefix = "item:create", keyType = RateLimitKeyType.USER, windowSeconds = 60, maxRequests = 10)
    public Result<ItemDetailData> create(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody CreateItemRequest request,
            HttpServletRequest httpRequest
    ) {
        ItemDetailData created = itemService.createItem(
                principal.userId(),
                new ItemService.CreateItemCommand(
                        request.title(),
                        request.description(),
                        request.price(),
                        request.originalPrice(),
                        request.itemCondition(),
                        request.categoryId(),
                        request.collegeId(),
                        request.pickupPointId(),
                        request.stock(),
                        request.imageKeys(),
                        request.turnstileToken()
                ),
                resolveClientIp(httpRequest)
        );
        return Result.ok(created);
    }

    @PutMapping("/{id:\\d+}")
    public Result<ItemDetailData> update(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id,
            @Valid @RequestBody UpdateItemRequest request
    ) {
        ItemDetailData updated = itemService.updateItem(
                principal.userId(),
                id,
                new ItemService.UpdateItemCommand(
                        request.title(),
                        request.description(),
                        request.price(),
                        request.originalPrice(),
                        request.itemCondition(),
                        request.categoryId(),
                        request.collegeId(),
                        request.pickupPointId(),
                        request.stock(),
                        request.imageKeys()
                )
        );
        return Result.ok(updated);
    }

    @PostMapping("/{id:\\d+}/off-shelf")
    public Result<Void> offShelf(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id
    ) {
        itemService.offShelf(principal.userId(), id);
        return Result.ok();
    }

    @PostMapping("/{id:\\d+}/on-shelf")
    public Result<Void> onShelf(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id
    ) {
        itemService.onShelf(principal.userId(), id);
        return Result.ok();
    }

    @GetMapping("/mine")
    public Result<PageResult<ItemSummaryData>> myItems(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(value = "status", required = false) ItemStatus status,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "12") int size
    ) {
        return Result.ok(itemService.listMyItems(principal.userId(), status, page, size));
    }

    private String resolveClientIp(HttpServletRequest request) {
        String cfIp = request.getHeader("CF-Connecting-IP");
        if (cfIp != null && !cfIp.isBlank()) {
            return cfIp.trim();
        }
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
