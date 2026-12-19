package com.campus.trading.api.websocket;

import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.domain.auth.AuthService;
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
    void connectRejectsMissingOrRevokedJwtAndAcceptsValidJwt() {
        StompHeaderAccessor noAuth = StompHeaderAccessor.create(StompCommand.CONNECT);
        noAuth.setLeaveMutable(true);
        Message<byte[]> unauthMsg = MessageBuilder.createMessage(new byte[0], noAuth.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(unauthMsg, channel))
                .isInstanceOf(MessageDeliveryException.class);

        String validToken = jwtTokenProvider.generateAccessToken(20L, "STUDENT");
        when(authService.isAccessTokenValid(eq(20L), any())).thenReturn(false, true);

        StompHeaderAccessor revoked = StompHeaderAccessor.create(StompCommand.CONNECT);
        revoked.setNativeHeader("Authorization", "Bearer " + validToken);
        revoked.setLeaveMutable(true);
        assertThatThrownBy(() -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], revoked.getMessageHeaders()), channel))
                .isInstanceOf(MessageDeliveryException.class);

        StompHeaderAccessor ok = StompHeaderAccessor.create(StompCommand.CONNECT);
        ok.setNativeHeader("Authorization", "Bearer " + validToken);
        ok.setLeaveMutable(true);
        Message<?> result = interceptor.preSend(MessageBuilder.createMessage(new byte[0], ok.getMessageHeaders()), channel);
        StompHeaderAccessor wrapped = StompHeaderAccessor.wrap(result);
        assertThat(wrapped.getUser()).isNotNull();
        assertThat(wrapped.getUser().getName()).isEqualTo("20");
    }

    @Test
    void subscribeAllowsOnlyOwnUserQueuesAndBlocksForeignDestinations() {
        StompUserPrincipal principal = new StompUserPrincipal(20L, com.campus.trading.domain.user.UserRole.STUDENT);

        StompHeaderAccessor allowed = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        allowed.setUser(principal);
        allowed.setDestination("/user/queue/chat");
        assertThat(interceptor.preSend(MessageBuilder.createMessage(new byte[0], allowed.getMessageHeaders()), channel))
                .isNotNull();

        StompHeaderAccessor forbidden = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        forbidden.setUser(principal);
        forbidden.setDestination("/user/10/queue/chat");
        assertThatThrownBy(() -> interceptor.preSend(MessageBuilder.createMessage(new byte[0], forbidden.getMessageHeaders()), channel))
                .isInstanceOf(MessageDeliveryException.class);
    }
}
