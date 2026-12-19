package com.campus.trading.api.controller;

import com.campus.trading.api.audit.AdminAudit;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.api.Result;
import com.campus.trading.domain.governance.AdminModerationService;
import com.campus.trading.domain.governance.AdminUserSummaryData;
import com.campus.trading.domain.governance.BanCascadeResult;
import com.campus.trading.domain.user.UserStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class AdminModerationController {

    private final AdminModerationService moderationService;

    public AdminModerationController(AdminModerationService moderationService) {
        this.moderationService = moderationService;
    }

    @GetMapping("/users")
    public Result<PageResult<AdminUserSummaryData>> listUsers(
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "status", required = false) UserStatus status,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return Result.ok(moderationService.listUsers(keyword, status, page, size));
    }

    @PostMapping("/users/{id:\\d+}/ban")
    @AdminAudit(action = "BAN_USER", targetType = "USER", targetIdParam = "id", summary = "封禁用户并级联下架商品与取消在途订单")
    public Result<BanCascadeResult> banUser(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable("id") Long id,
            @Valid @RequestBody(required = false) ModerationReasonRequest req
    ) {
        String reason = req != null ? req.reason() : null;
        return Result.ok(moderationService.banUser(admin.userId(), id, reason));
    }

    @PostMapping("/users/{id:\\d+}/unban")
    @AdminAudit(action = "UNBAN_USER", targetType = "USER", targetIdParam = "id", summary = "解除用户封禁")
    public Result<Void> unbanUser(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable("id") Long id
    ) {
        moderationService.unbanUser(admin.userId(), id);
        return Result.ok();
    }

    @PostMapping("/items/{id:\\d+}/remove")
    @AdminAudit(action = "FORCE_REMOVE_ITEM", targetType = "ITEM", targetIdParam = "id", summary = "强制下架违规商品")
    public Result<ForceRemoveItemResponse> forceRemoveItem(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable("id") Long id,
            @Valid @RequestBody(required = false) ModerationReasonRequest req
    ) {
        String reason = req != null ? req.reason() : null;
        int cancelled = moderationService.forceRemoveItem(admin.userId(), id, reason);
        return Result.ok(new ForceRemoveItemResponse(id, cancelled));
    }

    @PostMapping("/orders/{id:\\d+}/force-cancel")
    @AdminAudit(action = "FORCE_CANCEL_ORDER", targetType = "ORDER", targetIdParam = "id", summary = "管理员裁决强制取消订单")
    public Result<Void> forceCancelOrder(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable("id") Long id,
            @Valid @RequestBody(required = false) ForceCancelOrderRequest req
    ) {
        Long faultUserId = req != null ? req.faultUserId() : null;
        String reason = req != null ? req.reason() : null;
        moderationService.forceCancelOrderWithFault(admin.userId(), id, faultUserId, reason);
        return Result.ok();
    }

    public record ModerationReasonRequest(@Size(max = 200) String reason) {
    }

    public record ForceCancelOrderRequest(Long faultUserId, @Size(max = 200) String reason) {
    }

    public record ForceRemoveItemResponse(Long itemId, int cancelledOrders) {
    }
}
