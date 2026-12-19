package com.campus.trading.domain.notification;

import com.campus.trading.domain.realtime.RealtimeMessageGateway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;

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

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void notifyUserAfterCommitSafelyStillPushesRealtimeWhenTriggeredInsideOuterTransactionAfterCommit() {
        AbstractPlatformTransactionManager fakeTxManager = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {
            }

            @Override
            protected void doCommit(DefaultTransactionStatus status) {
            }

            @Override
            protected void doRollback(DefaultTransactionStatus status) {
            }
        };
        NotificationService txAwareService = new NotificationService(notificationMapper, realtimeMessageGateway, fakeTxManager);

        doAnswer(inv -> {
            NotificationEntity e = inv.getArgument(0);
            e.setId(902L);
            return 1;
        }).when(notificationMapper).insert(any(NotificationEntity.class));

        // Simulate an active outer Spring transaction committing and firing its frozen afterCommit list
        TransactionSynchronizationManager.initSynchronization();
        txAwareService.notifyUserAfterCommitSafely(
                10L, NotificationType.ORDER_CANCELLED, "封禁取消", "订单已自动关闭", "ORDER", 501L
        );
        List<TransactionSynchronization> frozenSnapshot = new ArrayList<>(TransactionSynchronizationManager.getSynchronizations());
        for (TransactionSynchronization sync : frozenSnapshot) {
            sync.afterCommit();
        }
        TransactionSynchronizationManager.clearSynchronization();

        verify(notificationMapper).insert(any(NotificationEntity.class));
        verify(realtimeMessageGateway).pushNotification(eq(10L), any(NotificationData.class));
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
