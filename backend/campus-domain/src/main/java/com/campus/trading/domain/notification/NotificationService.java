package com.campus.trading.domain.notification;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.text.TextTruncator;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.realtime.RealtimeMessageGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationMapper notificationMapper;
    private final RealtimeMessageGateway realtimeMessageGateway;
    private final TransactionTemplate requiresNewTxTemplate;

    @Autowired
    public NotificationService(
            NotificationMapper notificationMapper,
            RealtimeMessageGateway realtimeMessageGateway,
            ObjectProvider<PlatformTransactionManager> txManagerProvider
    ) {
        this(notificationMapper, realtimeMessageGateway, txManagerProvider != null ? txManagerProvider.getIfAvailable() : null);
    }

    NotificationService(NotificationMapper notificationMapper, RealtimeMessageGateway realtimeMessageGateway) {
        this(notificationMapper, realtimeMessageGateway, (PlatformTransactionManager) null);
    }

    NotificationService(
            NotificationMapper notificationMapper,
            RealtimeMessageGateway realtimeMessageGateway,
            PlatformTransactionManager txManager
    ) {
        this.notificationMapper = notificationMapper;
        this.realtimeMessageGateway = realtimeMessageGateway;
        if (txManager != null) {
            TransactionTemplate tpl = new TransactionTemplate(txManager);
            tpl.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.requiresNewTxTemplate = tpl;
        } else {
            this.requiresNewTxTemplate = null;
        }
    }

    public NotificationData notifyUser(
            Long userId,
            NotificationType type,
            String title,
            String content,
            String refType,
            Long refId
    ) {
        if (userId == null || type == null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now(OrderService.APP_ZONE);
        NotificationEntity entity = new NotificationEntity();
        entity.setUserId(userId);
        entity.setType(type.name());
        entity.setTitle(truncate(title, 120));
        entity.setContent(truncate(content, 500));
        entity.setRefType(refType);
        entity.setRefId(refId);
        entity.setReadFlag(false);
        entity.setCreatedAt(now);
        notificationMapper.insert(entity);

        NotificationData data = toData(entity);
        pushAfterCommit(userId, data);
        return data;
    }

    /**
     * Persists and pushes a notification strictly after any enclosing transaction commits,
     * executing in a fresh REQUIRES_NEW transaction so nested TransactionSynchronizations
     * fire reliably and notification failures can never roll back business mutations.
     */
    public void notifyUserAfterCommitSafely(
            Long userId,
            NotificationType type,
            String title,
            String content,
            String refType,
            Long refId
    ) {
        if (userId == null || type == null) {
            return;
        }
        Runnable deliver = () -> {
            try {
                if (requiresNewTxTemplate != null) {
                    requiresNewTxTemplate.executeWithoutResult(status ->
                            notifyUser(userId, type, title, content, refType, refId)
                    );
                } else {
                    notifyUser(userId, type, title, content, refType, refId);
                }
            } catch (Exception ex) {
                log.warn("Non-fatal notification failure for user {} type {} refId {}: {}",
                        userId, type, refId, ex.getMessage());
            }
        };

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deliver.run();
                }
            });
        } else {
            deliver.run();
        }
    }

    public PageResult<NotificationData> listNotifications(Long userId, boolean unreadOnly, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));

        LambdaQueryWrapper<NotificationEntity> wrapper = new LambdaQueryWrapper<NotificationEntity>()
                .eq(NotificationEntity::getUserId, userId)
                .orderByDesc(NotificationEntity::getCreatedAt)
                .orderByDesc(NotificationEntity::getId);
        if (unreadOnly) {
            wrapper.eq(NotificationEntity::getReadFlag, false);
        }
        Page<NotificationEntity> result = notificationMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        List<NotificationData> records = result.getRecords().stream().map(this::toData).toList();
        return new PageResult<>(records, result.getTotal(), safePage, safeSize);
    }

    public long countUnread(Long userId) {
        return notificationMapper.countUnread(userId);
    }

    public void markRead(Long userId, Long notificationId) {
        notificationMapper.markRead(notificationId, userId);
    }

    public void markAllRead(Long userId) {
        notificationMapper.markAllRead(userId);
    }

    private void pushAfterCommit(Long userId, NotificationData data) {
        Runnable push = () -> {
            try {
                realtimeMessageGateway.pushNotification(userId, data);
            } catch (Exception ex) {
                log.warn("Failed to push realtime notification {} to user {}: {}", data.id(), userId, ex.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    push.run();
                }
            });
        } else {
            push.run();
        }
    }

    private NotificationData toData(NotificationEntity e) {
        return new NotificationData(
                e.getId(),
                NotificationType.valueOf(e.getType()),
                e.getTitle(),
                e.getContent(),
                e.getRefType(),
                e.getRefId(),
                Boolean.TRUE.equals(e.getReadFlag()),
                e.getCreatedAt()
        );
    }

    private String truncate(String raw, int max) {
        if (raw == null) {
            return "";
        }
        return TextTruncator.truncate(raw, max);
    }
}
