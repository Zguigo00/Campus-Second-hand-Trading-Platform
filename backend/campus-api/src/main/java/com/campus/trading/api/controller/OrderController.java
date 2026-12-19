package com.campus.trading.api.controller;

import com.campus.trading.api.dto.order.CancelOrderRequest;
import com.campus.trading.api.dto.order.CompleteOrderRequest;
import com.campus.trading.api.dto.order.ConfirmOrderRequest;
import com.campus.trading.api.dto.order.CreateOrderRequest;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.api.Result;
import com.campus.trading.common.idempotent.IdempotencyTokenService;
import com.campus.trading.common.idempotent.Idempotent;
import com.campus.trading.common.ratelimit.RateLimit;
import com.campus.trading.common.ratelimit.RateLimitKeyType;
import com.campus.trading.domain.order.OrderDetailData;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.order.OrderStatus;
import com.campus.trading.domain.order.OrderSummaryData;
import com.campus.trading.domain.order.PlaceOrderCommand;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;
    private final IdempotencyTokenService idempotencyTokenService;

    public OrderController(OrderService orderService, IdempotencyTokenService idempotencyTokenService) {
        this.orderService = orderService;
        this.idempotencyTokenService = idempotencyTokenService;
    }

    @PostMapping("/idempotency-token")
    @RateLimit(prefix = "order:idem", keyType = RateLimitKeyType.USER, windowSeconds = 60, maxRequests = 20)
    public Result<IdempotencyTokenResponse> issueIdempotencyToken(@AuthenticationPrincipal AuthenticatedUser principal) {
        String token = idempotencyTokenService.issueToken(principal.userId());
        return Result.ok(new IdempotencyTokenResponse(token, 600));
    }

    @PostMapping
    @Idempotent
    @RateLimit(prefix = "order:create", keyType = RateLimitKeyType.USER, windowSeconds = 10, maxRequests = 5)
    public Result<OrderDetailData> createOrder(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody CreateOrderRequest request
    ) {
        OrderDetailData detail = orderService.placeOrder(
                principal.userId(),
                new PlaceOrderCommand(
                        request.itemId(),
                        request.resolvedQuantity(),
                        request.pickupPointId(),
                        request.meetupTimeNote()
                )
        );
        return Result.ok(detail);
    }

    @GetMapping
    public Result<PageResult<OrderSummaryData>> listOrders(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(name = "role", defaultValue = "BUYER") String role,
            @RequestParam(name = "status", required = false) OrderStatus status,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "10") int size
    ) {
        return Result.ok(orderService.listOrders(principal.userId(), role, status, page, size));
    }

    @GetMapping("/{id:\\d+}")
    public Result<OrderDetailData> getOrderDetail(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id
    ) {
        return Result.ok(orderService.getOrderDetail(principal.userId(), id));
    }

    @PostMapping("/{id:\\d+}/confirm")
    public Result<OrderDetailData> confirmOrder(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id,
            @Valid @RequestBody(required = false) ConfirmOrderRequest request
    ) {
        Long pickupPointId = request != null ? request.pickupPointId() : null;
        String meetupTimeNote = request != null ? request.meetupTimeNote() : null;
        return Result.ok(orderService.confirmOrder(principal.userId(), id, pickupPointId, meetupTimeNote));
    }

    @PostMapping("/{id:\\d+}/cancel")
    public Result<OrderDetailData> cancelPendingOrder(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id,
            @Valid @RequestBody(required = false) CancelOrderRequest request
    ) {
        String reason = request != null ? request.reason() : null;
        return Result.ok(orderService.cancelPendingByBuyer(principal.userId(), id, reason));
    }

    @PostMapping("/{id:\\d+}/reject")
    public Result<OrderDetailData> rejectPendingOrder(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id,
            @Valid @RequestBody(required = false) CancelOrderRequest request
    ) {
        String reason = request != null ? request.reason() : null;
        return Result.ok(orderService.rejectPendingBySeller(principal.userId(), id, reason));
    }

    @PostMapping("/{id:\\d+}/complete")
    @RateLimit(prefix = "order:complete", keyType = RateLimitKeyType.USER, windowSeconds = 60, maxRequests = 5)
    public Result<OrderDetailData> completeOrder(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id,
            @Valid @RequestBody(required = false) CompleteOrderRequest request
    ) {
        String verifyCode = request != null ? request.verifyCode() : null;
        return Result.ok(orderService.completeOrder(principal.userId(), id, verifyCode));
    }

    @PostMapping("/{id:\\d+}/cancel-request")
    public Result<OrderDetailData> requestMeetupCancel(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id,
            @Valid @RequestBody CancelOrderRequest request
    ) {
        return Result.ok(orderService.requestMeetupCancel(principal.userId(), id, request.reason()));
    }

    @PostMapping("/{id:\\d+}/cancel-approve")
    public Result<OrderDetailData> approveMeetupCancel(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id
    ) {
        return Result.ok(orderService.approveMeetupCancel(principal.userId(), id));
    }

    @PostMapping("/{id:\\d+}/cancel-reject")
    public Result<OrderDetailData> rejectMeetupCancel(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id
    ) {
        return Result.ok(orderService.rejectMeetupCancel(principal.userId(), id));
    }

    public record IdempotencyTokenResponse(String token, int expiresInSeconds) {
    }
}
