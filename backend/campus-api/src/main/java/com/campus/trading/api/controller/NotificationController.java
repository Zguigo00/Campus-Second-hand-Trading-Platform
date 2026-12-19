package com.campus.trading.api.controller;

import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.api.Result;
import com.campus.trading.domain.notification.NotificationData;
import com.campus.trading.domain.notification.NotificationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public Result<PageResult<NotificationData>> listNotifications(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(name = "unreadOnly", defaultValue = "false") boolean unreadOnly,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return Result.ok(notificationService.listNotifications(principal.userId(), unreadOnly, page, size));
    }

    @GetMapping("/unread-count")
    public Result<UnreadCountResponse> countUnread(@AuthenticationPrincipal AuthenticatedUser principal) {
        return Result.ok(new UnreadCountResponse(notificationService.countUnread(principal.userId())));
    }

    @PostMapping("/{id:\\d+}/read")
    public Result<Void> markRead(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id
    ) {
        notificationService.markRead(principal.userId(), id);
        return Result.ok();
    }

    @PostMapping("/read-all")
    public Result<Void> markAllRead(@AuthenticationPrincipal AuthenticatedUser principal) {
        notificationService.markAllRead(principal.userId());
        return Result.ok();
    }

    public record UnreadCountResponse(long unreadCount) {
    }
}
