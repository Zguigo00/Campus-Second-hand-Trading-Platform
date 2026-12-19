package com.campus.trading.domain.notification;

import com.campus.trading.domain.realtime.RealtimeMessageGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationMapper notificationMapper;
    @Mock
    private RealtimeMessageGateway realtimeMessageGateway;

    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        notificationService = new NotificationService(notificationMapper, realtimeMessageGateway);
    }

    @Test
    void notifyUserPersistsUnreadNotificationAndPushesRealtime() {
        doAnswer(inv -> {
            NotificationEntity e = inv.getArgument(0);
            e.setId(901L);
            return 1;
        }).when(notificationMapper).insert(any(NotificationEntity.class));

        NotificationData data = notificationService.notifyUser(
                10L,
                NotificationType.ORDER_CREATED,
                "您有新的商品预订订单",
                "买家预订了您的「高数辅导书」，请在24小时内确认接单",
                "ORDER",
                501L
        );

        assertThat(data.id()).isEqualTo(901L);
        assertThat(data.type()).isEqualTo(NotificationType.ORDER_CREATED);
        assertThat(data.read()).isFalse();

        ArgumentCaptor<NotificationEntity> cap = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationMapper).insert(cap.capture());
        assertThat(cap.getValue().getUserId()).isEqualTo(10L);
        assertThat(cap.getValue().getReadFlag()).isFalse();
        assertThat(cap.getValue().getRefType()).isEqualTo("ORDER");
        assertThat(cap.getValue().getRefId()).isEqualTo(501L);

        verify(realtimeMessageGateway).pushNotification(eq(10L), eq(data));
    }

    @Test
    void markReadAndMarkAllReadScopeStrictlyToCurrentUser() {
        when(notificationMapper.countUnread(10L)).thenReturn(3L);
        assertThat(notificationService.countUnread(10L)).isEqualTo(3L);

        notificationService.markRead(10L, 901L);
        notificationService.markAllRead(10L);

        verify(notificationMapper).markRead(901L, 10L);
        verify(notificationMapper).markAllRead(10L);
    }
}
