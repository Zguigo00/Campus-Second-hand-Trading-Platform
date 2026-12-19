package com.campus.trading.api.controller;

import com.campus.trading.api.dto.chat.OpenChatSessionRequest;
import com.campus.trading.api.dto.chat.SendChatMessageRequest;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.api.websocket.StompUserPrincipal;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.api.Result;
import com.campus.trading.common.ratelimit.RateLimit;
import com.campus.trading.common.ratelimit.RateLimitKeyType;
import com.campus.trading.domain.chat.ChatMessageData;
import com.campus.trading.domain.chat.ChatService;
import com.campus.trading.domain.chat.ChatSessionData;
import jakarta.validation.Valid;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping("/sessions")
    public Result<ChatSessionData> openSession(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody OpenChatSessionRequest request
    ) {
        return Result.ok(chatService.openOrGetSession(principal.userId(), request.itemId()));
    }

    @GetMapping("/sessions")
    public Result<List<ChatSessionData>> listSessions(@AuthenticationPrincipal AuthenticatedUser principal) {
        return Result.ok(chatService.listSessions(principal.userId()));
    }

    @GetMapping("/unread-count")
    public Result<UnreadChatResponse> countUnread(@AuthenticationPrincipal AuthenticatedUser principal) {
        return Result.ok(new UnreadChatResponse(chatService.countTotalUnread(principal.userId())));
    }

    @GetMapping("/sessions/{sessionId:\\d+}/messages")
    public Result<PageResult<ChatMessageData>> listMessages(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("sessionId") Long sessionId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "30") int size
    ) {
        return Result.ok(chatService.listMessages(principal.userId(), sessionId, page, size));
    }

    @PostMapping("/sessions/{sessionId:\\d+}/messages")
    @RateLimit(prefix = "chat:send", keyType = RateLimitKeyType.USER, windowSeconds = 10, maxRequests = 15)
    public Result<ChatMessageData> sendMessage(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("sessionId") Long sessionId,
            @Valid @RequestBody SendChatMessageRequest request
    ) {
        return Result.ok(chatService.sendMessage(principal.userId(), sessionId, request.content()));
    }

    @PostMapping("/sessions/{sessionId:\\d+}/read")
    public Result<Void> markRead(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("sessionId") Long sessionId
    ) {
        chatService.markSessionRead(principal.userId(), sessionId);
        return Result.ok();
    }

    @MessageMapping("/chat.send")
    public void sendViaStomp(@Payload StompSendMessagePayload payload, Principal principal) {
        if (principal instanceof StompUserPrincipal stompUser && payload != null && payload.sessionId() != null) {
            chatService.sendMessage(stompUser.userId(), payload.sessionId(), payload.content());
        }
    }

    public record UnreadChatResponse(long unreadCount) {
    }

    public record StompSendMessagePayload(Long sessionId, String content) {
    }
}
