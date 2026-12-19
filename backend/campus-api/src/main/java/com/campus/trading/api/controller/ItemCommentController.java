package com.campus.trading.api.controller;

import com.campus.trading.api.dto.comment.CreateCommentRequest;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.api.Result;
import com.campus.trading.common.ratelimit.RateLimit;
import com.campus.trading.common.ratelimit.RateLimitKeyType;
import com.campus.trading.domain.comment.ItemCommentData;
import com.campus.trading.domain.comment.ItemCommentService;
import com.campus.trading.domain.user.UserRole;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ItemCommentController {

    private final ItemCommentService commentService;

    public ItemCommentController(ItemCommentService commentService) {
        this.commentService = commentService;
    }

    @GetMapping("/api/items/{itemId:\\d+}/comments")
    public Result<PageResult<ItemCommentData>> listComments(
            @PathVariable("itemId") Long itemId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "10") int size
    ) {
        return Result.ok(commentService.listComments(itemId, page, size));
    }

    @PostMapping("/api/items/{itemId:\\d+}/comments")
    @RateLimit(prefix = "comment:create", keyType = RateLimitKeyType.USER, windowSeconds = 60, maxRequests = 15)
    public Result<ItemCommentData> createComment(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("itemId") Long itemId,
            @Valid @RequestBody CreateCommentRequest request
    ) {
        return Result.ok(commentService.createComment(principal.userId(), itemId, request.parentId(), request.content()));
    }

    @DeleteMapping("/api/comments/{commentId:\\d+}")
    public Result<Void> deleteComment(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("commentId") Long commentId
    ) {
        boolean isAdmin = principal.role() == UserRole.ADMIN;
        commentService.deleteComment(principal.userId(), isAdmin, commentId);
        return Result.ok();
    }
}
