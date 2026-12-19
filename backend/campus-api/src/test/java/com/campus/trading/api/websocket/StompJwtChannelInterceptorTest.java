package com.campus.trading.api.websocket;

import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StompJwtChannelInterceptorTest {

    @Mock
    private AuthService authService;
    @Mock
    private MessageChannel channel;

    private JwtTokenProvider jwtTokenProvider;
    private StompJwtChannelInterceptor interceptor;

    @BeforeEach
    void setUp() {
        JwtProperties props = new JwtProperties();
        props.setSecret("stomp-jwt-interceptor-test-secret-at-least-32-bytes");
        props.setAccessTtlSeconds(1800);
        jwtTokenProvider = new JwtTokenProvider(props);
        interceptor = new StompJwtChannelInterceptor(jwtTokenProvider, authService);
    }

    @Test
    void connectAndStompHandshakeValidateJwtRevocationAndRole() {
        StompHeaderAccessor noAuth = StompHeaderAccessor.create(StompCommand.CONNECT);
        noAuth.setLeaveMutable(true);
        assertThatThrownBy(() -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], noAuth.getMessageHeaders()), channel))
                .isInstanceOf(MessageDeliveryException.class);

        StompHeaderAccessor stompNoAuth = StompHeaderAccessor.create(StompCommand.STOMP);
        stompNoAuth.setLeaveMutable(true);
        assertThatThrownBy(() -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], stompNoAuth.getMessageHeaders()), channel))
                .isInstanceOf(MessageDeliveryException.class);

        String validToken = jwtTokenProvider.generateAccessToken(20L, "STUDENT");
        when(authService.isAccessTokenValid(eq(20L), any())).thenReturn(false, true, true);

        StompHeaderAccessor revoked = StompHeaderAccessor.create(StompCommand.CONNECT);
        revoked.setNativeHeader("Authorization", "Bearer " + validToken);
        revoked.setLeaveMutable(true);
        assertThatThrownBy(() -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], revoked.getMessageHeaders()), channel))
                .isInstanceOf(MessageDeliveryException.class);

        StompHeaderAccessor okConnect = StompHeaderAccessor.create(StompCommand.CONNECT);
        okConnect.setNativeHeader("Authorization", "Bearer " + validToken);
        okConnect.setLeaveMutable(true);
        Message<?> result = interceptor.preSend(MessageBuilder.createMessage(new byte[0], okConnect.getMessageHeaders()), channel);
        StompHeaderAccessor wrapped = StompHeaderAccessor.wrap(result);
        assertThat(wrapped.getUser()).isInstanceOf(StompUserPrincipal.class);
        assertThat(wrapped.getUser().getName()).isEqualTo("20");

        StompHeaderAccessor okStomp = StompHeaderAccessor.create(StompCommand.STOMP);
        okStomp.setNativeHeader("Authorization", "Bearer " + validToken);
        okStomp.setLeaveMutable(true);
        Message<?> stompResult = interceptor.preSend(MessageBuilder.createMessage(new byte[0], okStomp.getMessageHeaders()), channel);
        assertThat(StompHeaderAccessor.wrap(stompResult).getUser().getName()).isEqualTo("20");

        String badRoleToken = jwtTokenProvider.generateAccessToken(21L, "SUPER_HACKER");
        when(authService.isAccessTokenValid(eq(21L), any())).thenReturn(true);
        StompHeaderAccessor badRole = StompHeaderAccessor.create(StompCommand.CONNECT);
        badRole.setNativeHeader("Authorization", "Bearer " + badRoleToken);
        badRole.setLeaveMutable(true);
        assertThatThrownBy(() -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], badRole.getMessageHeaders()), channel))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    void subscribeAllowsOnlyOwnUserQueuesAndChecksRevocation() {
        Instant issuedAt = Instant.now();
        StompUserPrincipal principal = new StompUserPrincipal(20L, UserRole.STUDENT, issuedAt);
        when(authService.isAccessTokenValid(20L, issuedAt)).thenReturn(true, false);

        StompHeaderAccessor allowed = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        allowed.setUser(principal);
        allowed.setDestination("/user/queue/chat");
        assertThat(interceptor.preSend(MessageBuilder.createMessage(new byte[0], allowed.getMessageHeaders()), channel))
                .isNotNull();

        // After logout/ban revokes token, subsequent SUBSCRIBE must fail
        StompHeaderAccessor revokedSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        revokedSub.setUser(principal);
        revokedSub.setDestination("/user/queue/notifications");
        assertThatThrownBy(() -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], revokedSub.getMessageHeaders()), channel))
                .isInstanceOf(MessageDeliveryException.class);

        StompHeaderAccessor forbidden = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        forbidden.setUser(principal);
        forbidden.setDestination("/user/10/queue/chat");
        assertThatThrownBy(() -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], forbidden.getMessageHeaders()), channel))
                .isInstanceOf(MessageDeliveryException.class);

        StompHeaderAccessor unauthSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        unauthSub.setDestination("/user/queue/chat");
        assertThatThrownBy(() -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], unauthSub.getMessageHeaders()), channel))
                .isInstanceOf(MessageDeliveryException.class);
    }

    @Test
    void directClientSendFramesAreStrictlyBlockedIncludingCrossUserQueues() {
        StompUserPrincipal principal = new StompUserPrincipal(20L, UserRole.STUDENT, Instant.now());

        for (String dest : new String[]{
                "/user/10/queue/notifications",
                "/user/10/queue/chat",
                "/queue/chat",
                "/app/chat.send"
        }) {
            StompHeaderAccessor send = StompHeaderAccessor.create(StompCommand.SEND);
            send.setUser(principal);
            send.setDestination(dest);
            assertThatThrownBy(() -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], send.getMessageHeaders()), channel))
                    .isInstanceOf(MessageDeliveryException.class);
        }
    }
}
