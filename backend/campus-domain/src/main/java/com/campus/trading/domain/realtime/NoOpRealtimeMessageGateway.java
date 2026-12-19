package com.campus.trading.domain.realtime;

import com.campus.trading.domain.notification.NotificationData;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnMissingBean(RealtimeMessageGateway.class)
public class NoOpRealtimeMessageGateway implements RealtimeMessageGateway {

    @Override
    public void pushNotification(Long userId, NotificationData notification) {
        // Replaced by StompRealtimeGateway in campus-api when WebSocket transport is active
    }

    @Override
    public void pushChatMessage(Long receiverUserId, Object messagePayload) {
        // Replaced by StompRealtimeGateway in campus-api when WebSocket transport is active
    }
}
