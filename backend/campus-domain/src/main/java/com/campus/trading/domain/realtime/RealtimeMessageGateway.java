package com.campus.trading.domain.realtime;

import com.campus.trading.domain.notification.NotificationData;

public interface RealtimeMessageGateway {

    void pushNotification(Long userId, NotificationData notification);

    void pushChatMessage(Long receiverUserId, Object messagePayload);
}
