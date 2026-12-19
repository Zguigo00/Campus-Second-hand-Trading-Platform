package com.campus.trading.api.websocket;

import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.user.UserRole;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class StompJwtChannelInterceptor implements ChannelInterceptor {

    private static final Set<String> ALLOWED_SUBSCRIBE_DESTINATIONS = Set.of(
            "/user/queue/chat",
            "/user/queue/notifications"
    );

    private final JwtTokenProvider jwtTokenProvider;
    private final AuthService authService;

    public StompJwtChannelInterceptor(JwtTokenProvider jwtTokenProvider, AuthService authService) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.authService = authService;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand cmd = accessor.getCommand();
        if (cmd == StompCommand.CONNECT || cmd == StompCommand.STOMP) {
            String authHeader = accessor.getFirstNativeHeader("Authorization");
            if (authHeader == null) {
                authHeader = accessor.getFirstNativeHeader("authorization");
            }
            if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                throw new MessageDeliveryException(message, "Missing Bearer token on STOMP CONNECT");
            }
            String token = authHeader.substring(7).trim();
            JwtTokenProvider.ParsedJwt parsed;
            try {
                parsed = jwtTokenProvider.parseAndValidate(token);
            } catch (Exception ex) {
                throw new MessageDeliveryException(message, "Invalid or expired JWT on STOMP CONNECT", ex);
            }
            if (!authService.isAccessTokenValid(parsed.userId(), parsed.issuedAt())) {
                throw new MessageDeliveryException(message, "Revoked JWT on STOMP CONNECT");
            }
            UserRole role;
            try {
                if (parsed.role() == null) {
                    throw new IllegalArgumentException("Missing role claim");
                }
                role = UserRole.valueOf(parsed.role());
            } catch (IllegalArgumentException ex) {
                throw new MessageDeliveryException(message, "Invalid JWT role on STOMP CONNECT", ex);
            }
            accessor.setUser(new StompUserPrincipal(parsed.userId(), role, parsed.issuedAt()));
            return message;
        }
        if (cmd == StompCommand.SUBSCRIBE) {
            if (!(accessor.getUser() instanceof StompUserPrincipal principal)) {
                throw new MessageDeliveryException(message, "Unauthenticated STOMP SUBSCRIBE");
            }
            if (!authService.isAccessTokenValid(principal.userId(), principal.issuedAt())) {
                throw new MessageDeliveryException(message, "Revoked JWT on STOMP SUBSCRIBE");
            }
            String destination = accessor.getDestination();
            if (destination == null || !ALLOWED_SUBSCRIBE_DESTINATIONS.contains(destination)) {
                throw new MessageDeliveryException(message, "Forbidden STOMP destination: " + destination);
            }
            return message;
        }
        if (cmd == StompCommand.SEND) {
            throw new MessageDeliveryException(message, "Direct client STOMP SEND is forbidden; use REST APIs");
        }
        return message;
    }
}
