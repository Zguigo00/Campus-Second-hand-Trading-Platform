package com.campus.trading.api.controller;

import com.campus.trading.api.dto.item.CreateItemRequest;
import com.campus.trading.api.dto.item.UpdateItemRequest;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.api.Result;
import com.campus.trading.common.ratelimit.RateLimit;
import com.campus.trading.common.ratelimit.RateLimitKeyType;
import com.campus.trading.domain.auth.TurnstileVerifier;
import com.campus.trading.domain.item.ItemCondition;
import com.campus.trading.domain.item.ItemDetailData;
import com.campus.trading.domain.item.ItemQueryService;
import com.campus.trading.domain.item.ItemSearchQuery;
import com.campus.trading.domain.item.ItemService;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.item.ItemSummaryData;
import com.campus.trading.domain.user.UserRole;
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

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/items")
public class ItemController {

    private final ItemService itemService;
    private final ItemQueryService itemQueryService;
    private final TurnstileVerifier turnstileVerifier;

    public ItemController(
            ItemService itemService,
            ItemQueryService itemQueryService,
            TurnstileVerifier turnstileVerifier
    ) {
        this.itemService = itemService;
        this.itemQueryService = itemQueryService;
        this.turnstileVerifier = turnstileVerifier;
    }

    @GetMapping
    public Result<PageResult<ItemSummaryData>> search(
            @RequestParam(value = "categoryId", required = false) Long categoryId,
            @RequestParam(value = "collegeId", required = false) Long collegeId,
            @RequestParam(value = "pickupPointId", required = false) Long pickupPointId,
            @RequestParam(value = "condition", required = false) ItemCondition condition,
            @RequestParam(value = "minPrice", required = false) BigDecimal minPrice,
            @RequestParam(value = "maxPrice", required = false) BigDecimal maxPrice,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "sort", defaultValue = "LATEST") ItemSearchQuery.SortBy sort,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "12") int size
    ) {
        ItemSearchQuery query = new ItemSearchQuery(
                categoryId, collegeId, pickupPointId, condition, minPrice, maxPrice, keyword, sort, page, size
        );
        return Result.ok(itemQueryService.searchItems(query));
    }

    @GetMapping("/hot")
    public Result<List<ItemSummaryData>> hot(@RequestParam(value = "limit", defaultValue = "8") int limit) {
        return Result.ok(itemQueryService.listHotItems(limit));
    }

    @GetMapping("/{id:\\d+}")
    public Result<ItemDetailData> detail(
            @PathVariable("id") Long id,
            @AuthenticationPrincipal AuthenticatedUser principal
    ) {
        Long viewerId = principal != null ? principal.userId() : null;
        boolean isAdmin = principal != null && principal.role() == UserRole.ADMIN;
        return Result.ok(itemQueryService.getItemDetail(id, viewerId, isAdmin));
    }

    @PostMapping
    @RateLimit(prefix = "item:create", keyType = RateLimitKeyType.USER, windowSeconds = 60, maxRequests = 10)
    public Result<ItemDetailData> create(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody CreateItemRequest request,
            HttpServletRequest httpRequest
    ) {
        // Verify Cloudflare Turnstile BEFORE entering @Transactional to avoid holding HikariCP connections
        turnstileVerifier.verify(request.turnstileToken(), "publish_item", resolveClientIp(httpRequest));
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
                        request.pickupLocation(),
                        request.stock(),
                        request.imageKeys(),
                        request.turnstileToken()
                )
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
                        request.pickupLocation(),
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
