package com.campus.trading.api.websocket;

import com.campus.trading.domain.notification.NotificationData;
import com.campus.trading.domain.realtime.RealtimeMessageGateway;
import org.springframework.context.annotation.Primary;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

@Primary
@Component
public class StompRealtimeGateway implements RealtimeMessageGateway {

    private final SimpMessagingTemplate messagingTemplate;

    public StompRealtimeGateway(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @Override
    public void pushNotification(Long userId, NotificationData notification) {
        if (userId != null && notification != null) {
            messagingTemplate.convertAndSendToUser(String.valueOf(userId), "/queue/notifications", notification);
        }
    }

    @Override
    public void pushChatMessage(Long receiverUserId, Object messagePayload) {
        if (receiverUserId != null && messagePayload != null) {
            messagingTemplate.convertAndSendToUser(String.valueOf(receiverUserId), "/queue/chat", messagePayload);
        }
    }
}
