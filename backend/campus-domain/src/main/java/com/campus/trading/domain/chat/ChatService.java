package com.campus.trading.domain.chat;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.common.text.TextTruncator;
import com.campus.trading.domain.item.ItemEntity;
import com.campus.trading.domain.item.ItemImageEntity;
import com.campus.trading.domain.item.ItemImageMapper;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.realtime.RealtimeMessageGateway;
import com.campus.trading.domain.storage.StorageService;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ChatSessionMapper sessionMapper;
    private final ChatMessageMapper messageMapper;
    private final ItemMapper itemMapper;
    private final ItemImageMapper itemImageMapper;
    private final UserMapper userMapper;
    private final StorageService storageService;
    private final DfaSensitiveWordFilter sensitiveWordFilter;
    private final RealtimeMessageGateway realtimeMessageGateway;

    public ChatService(
            ChatSessionMapper sessionMapper,
            ChatMessageMapper messageMapper,
            ItemMapper itemMapper,
            ItemImageMapper itemImageMapper,
            UserMapper userMapper,
            StorageService storageService,
            DfaSensitiveWordFilter sensitiveWordFilter,
            RealtimeMessageGateway realtimeMessageGateway
    ) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.itemMapper = itemMapper;
        this.itemImageMapper = itemImageMapper;
        this.userMapper = userMapper;
        this.storageService = storageService;
        this.sensitiveWordFilter = sensitiveWordFilter;
        this.realtimeMessageGateway = realtimeMessageGateway;
    }

    public ChatSessionData openOrGetSession(Long buyerId, Long itemId) {
        ItemEntity item = itemMapper.selectById(itemId);
        if (item == null || item.getStatus() == ItemStatus.REMOVED) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        if (buyerId.equals(item.getSellerId())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能与自己发起私聊");
        }

        ChatSessionEntity session = findSessionByTriple(itemId, buyerId, item.getSellerId());
        if (session == null) {
            LocalDateTime now = LocalDateTime.now(OrderService.APP_ZONE);
            ChatSessionEntity created = new ChatSessionEntity();
            created.setItemId(itemId);
            created.setBuyerId(buyerId);
            created.setSellerId(item.getSellerId());
            created.setLastMessageAt(now);
            created.setCreatedAt(now);
            try {
                sessionMapper.insert(created);
                session = created;
            } catch (DuplicateKeyException dup) {
                session = findSessionByTriple(itemId, buyerId, item.getSellerId());
            }
        }
        if (session == null) {
            throw new BusinessException(ErrorCode.CONFLICT, "私聊会话创建冲突，请重试");
        }
        return enrichSingleSession(session, buyerId, item);
    }

    public List<ChatSessionData> listSessions(Long userId) {
        Page<ChatSessionEntity> sessionPage = sessionMapper.selectPage(
                new Page<>(1, 100),
                new LambdaQueryWrapper<ChatSessionEntity>()
                        .and(w -> w.eq(ChatSessionEntity::getBuyerId, userId).or().eq(ChatSessionEntity::getSellerId, userId))
                        .orderByDesc(ChatSessionEntity::getLastMessageAt)
                        .orderByDesc(ChatSessionEntity::getId)
        );
        List<ChatSessionEntity> sessions = sessionPage != null && sessionPage.getRecords() != null
                ? sessionPage.getRecords()
                : List.of();
        if (sessions.isEmpty()) {
            return List.of();
        }

        Set<Long> sessionIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        for (ChatSessionEntity s : sessions) {
            sessionIds.add(s.getId());
            itemIds.add(s.getItemId());
            userIds.add(s.getBuyerId());
            userIds.add(s.getSellerId());
        }
        Map<Long, ItemEntity> itemMap = indexById(itemMapper.selectByIds(itemIds), ItemEntity::getId);
        Map<Long, UserEntity> userMap = indexById(userMapper.selectByIds(userIds), UserEntity::getId);
        Map<Long, String> coverMap = loadCoverUrls(itemIds);
        Map<Long, ChatMessageEntity> latestMsgMap = indexById(
                messageMapper.findLatestBySessionIds(sessionIds),
                ChatMessageEntity::getSessionId
        );
        Map<Long, Long> unreadMap = new HashMap<>();
        List<ChatMessageMapper.SessionUnreadRow> unreadRows = messageMapper.countUnreadGroupedBySession(userId);
        if (unreadRows != null) {
            for (ChatMessageMapper.SessionUnreadRow row : unreadRows) {
                unreadMap.put(row.sessionId(), row.unreadCount() != null ? row.unreadCount() : 0L);
            }
        }

        List<ChatSessionData> result = new ArrayList<>(sessions.size());
        for (ChatSessionEntity s : sessions) {
            ItemEntity item = itemMap.get(s.getItemId());
            Long counterpartyId = userId.equals(s.getBuyerId()) ? s.getSellerId() : s.getBuyerId();
            UserEntity counterparty = userMap.get(counterpartyId);
            ChatMessageEntity latest = latestMsgMap.get(s.getId());
            String preview = latest != null ? TextTruncator.truncateWithEllipsis(latest.getContent(), 60) : null;
            result.add(new ChatSessionData(
                    s.getId(),
                    s.getItemId(),
                    item != null ? item.getTitle() : "商品#" + s.getItemId(),
                    coverMap.get(s.getItemId()),
                    item != null ? item.getPrice() : null,
                    s.getBuyerId(),
                    s.getSellerId(),
                    counterpartyId,
                    counterparty != null ? counterparty.getNickname() : "校内同学",
                    counterparty != null ? counterparty.getCreditScore() : 100,
                    preview,
                    s.getLastMessageAt(),
                    unreadMap.getOrDefault(s.getId(), 0L)
            ));
        }
        return result;
    }

    public PageResult<ChatMessageData> listMessages(Long userId, Long sessionId, int page, int size) {
        ChatSessionEntity session = requireSessionParticipant(userId, sessionId);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));

        Page<ChatMessageEntity> msgPage = messageMapper.selectPage(
                new Page<>(safePage, safeSize),
                new LambdaQueryWrapper<ChatMessageEntity>()
                        .eq(ChatMessageEntity::getSessionId, session.getId())
                        .orderByDesc(ChatMessageEntity::getId)
        );
        List<ChatMessageData> chronological = new ArrayList<>(msgPage.getRecords().stream().map(this::toMessageData).toList());
        Collections.reverse(chronological);
        return new PageResult<>(chronological, msgPage.getTotal(), safePage, safeSize);
    }

    @Transactional
    public ChatMessageData sendMessage(Long senderId, Long sessionId, String rawContent) {
        ChatSessionEntity session = requireSessionParticipant(senderId, sessionId);
        String content = rawContent != null ? rawContent.trim() : "";
        if (content.isEmpty() || content.length() > 1000) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "私聊消息长度须在 1 至 1000 字之间");
        }
        if (sensitiveWordFilter.containsSensitiveWord(content)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "消息包含违规敏感词，无法发送");
        }

        Long receiverId = senderId.equals(session.getBuyerId()) ? session.getSellerId() : session.getBuyerId();
        LocalDateTime now = LocalDateTime.now(OrderService.APP_ZONE);

        ChatMessageEntity entity = new ChatMessageEntity();
        entity.setSessionId(session.getId());
        entity.setSenderId(senderId);
        entity.setReceiverId(receiverId);
        entity.setContent(content);
        entity.setReadFlag(false);
        entity.setCreatedAt(now);
        messageMapper.insert(entity);
        sessionMapper.touchLastMessageAt(session.getId(), now);

        ChatMessageData data = toMessageData(entity);
        pushAfterCommit(receiverId, senderId, data);
        return data;
    }

    @Transactional
    public void markSessionRead(Long userId, Long sessionId) {
        requireSessionParticipant(userId, sessionId);
        messageMapper.markSessionMessagesRead(sessionId, userId);
    }

    public long countTotalUnread(Long userId) {
        return messageMapper.countTotalUnread(userId);
    }

    private void pushAfterCommit(Long receiverId, Long senderId, ChatMessageData data) {
        Runnable push = () -> {
            try {
                realtimeMessageGateway.pushChatMessage(receiverId, data);
                realtimeMessageGateway.pushChatMessage(senderId, data);
            } catch (Exception ex) {
                log.warn("Failed to push realtime chat message {}: {}", data.id(), ex.getMessage());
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

    private ChatSessionEntity findSessionByTriple(Long itemId, Long buyerId, Long sellerId) {
        return sessionMapper.selectOne(new LambdaQueryWrapper<ChatSessionEntity>()
                .eq(ChatSessionEntity::getItemId, itemId)
                .eq(ChatSessionEntity::getBuyerId, buyerId)
                .eq(ChatSessionEntity::getSellerId, sellerId)
                .last("LIMIT 1"));
    }

    private ChatSessionEntity requireSessionParticipant(Long userId, Long sessionId) {
        ChatSessionEntity session = sessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "私聊会话不存在");
        }
        if (userId == null || (!userId.equals(session.getBuyerId()) && !userId.equals(session.getSellerId()))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该私聊会话");
        }
        return session;
    }

    private ChatSessionData enrichSingleSession(ChatSessionEntity s, Long viewerId, ItemEntity item) {
        Long counterpartyId = viewerId.equals(s.getBuyerId()) ? s.getSellerId() : s.getBuyerId();
        UserEntity counterparty = userMapper.selectById(counterpartyId);
        Map<Long, String> covers = loadCoverUrls(Set.of(s.getItemId()));
        ChatMessageEntity latest = messageMapper.findLatestBySession(s.getId());
        long unread = messageMapper.countSessionUnread(s.getId(), viewerId);
        return new ChatSessionData(
                s.getId(),
                s.getItemId(),
                item != null ? item.getTitle() : "商品#" + s.getItemId(),
                covers.get(s.getItemId()),
                item != null ? item.getPrice() : null,
                s.getBuyerId(),
                s.getSellerId(),
                counterpartyId,
                counterparty != null ? counterparty.getNickname() : "校内同学",
                counterparty != null ? counterparty.getCreditScore() : 100,
                latest != null ? TextTruncator.truncateWithEllipsis(latest.getContent(), 60) : null,
                s.getLastMessageAt(),
                unread
        );
    }

    private ChatMessageData toMessageData(ChatMessageEntity e) {
        return new ChatMessageData(
                e.getId(),
                e.getSessionId(),
                e.getSenderId(),
                e.getReceiverId(),
                e.getContent(),
                Boolean.TRUE.equals(e.getReadFlag()),
                e.getCreatedAt()
        );
    }

    private Map<Long, String> loadCoverUrls(Set<Long> itemIds) {
        if (itemIds == null || itemIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<ItemImageEntity> imgs = itemImageMapper.selectList(new LambdaQueryWrapper<ItemImageEntity>()
                .in(ItemImageEntity::getItemId, itemIds)
                .orderByAsc(ItemImageEntity::getSortOrder, ItemImageEntity::getId));
        Map<Long, String> covers = new HashMap<>();
        for (ItemImageEntity img : imgs) {
            covers.putIfAbsent(img.getItemId(), storageService.buildPublicUrl(img.getObjectKey()));
        }
        return covers;
    }

    private <T> Map<Long, T> indexById(List<T> list, java.util.function.Function<T, Long> idFn) {
        if (list == null || list.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, T> map = new HashMap<>(list.size());
        for (T item : list) {
            map.put(idFn.apply(item), item);
        }
        return map;
    }
}
