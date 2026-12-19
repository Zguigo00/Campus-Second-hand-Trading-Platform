package com.campus.trading.domain.comment;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.common.text.TextTruncator;
import com.campus.trading.domain.item.ItemEntity;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.notification.NotificationService;
import com.campus.trading.domain.notification.NotificationType;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ItemCommentService {

    private final ItemCommentMapper commentMapper;
    private final ItemMapper itemMapper;
    private final UserMapper userMapper;
    private final DfaSensitiveWordFilter sensitiveWordFilter;
    private final NotificationService notificationService;

    public ItemCommentService(
            ItemCommentMapper commentMapper,
            ItemMapper itemMapper,
            UserMapper userMapper,
            DfaSensitiveWordFilter sensitiveWordFilter,
            NotificationService notificationService
    ) {
        this.commentMapper = commentMapper;
        this.itemMapper = itemMapper;
        this.userMapper = userMapper;
        this.sensitiveWordFilter = sensitiveWordFilter;
        this.notificationService = notificationService;
    }

    public PageResult<ItemCommentData> listComments(Long itemId, int page, int size) {
        ItemEntity item = itemMapper.selectById(itemId);
        if (item == null || item.getStatus() == ItemStatus.REMOVED) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));

        Page<ItemCommentEntity> rootPage = commentMapper.selectPage(
                new Page<>(safePage, safeSize),
                new LambdaQueryWrapper<ItemCommentEntity>()
                        .eq(ItemCommentEntity::getItemId, itemId)
                        .isNull(ItemCommentEntity::getParentId)
                        .eq(ItemCommentEntity::getDeleted, false)
                        .orderByDesc(ItemCommentEntity::getCreatedAt)
                        .orderByDesc(ItemCommentEntity::getId)
        );
        List<ItemCommentEntity> roots = rootPage.getRecords();
        if (roots.isEmpty()) {
            return new PageResult<>(List.of(), rootPage.getTotal(), safePage, safeSize);
        }

        List<Long> rootIds = roots.stream().map(ItemCommentEntity::getId).toList();
        Page<ItemCommentEntity> replyPage = commentMapper.selectPage(
                new Page<>(1, 200),
                new LambdaQueryWrapper<ItemCommentEntity>()
                        .in(ItemCommentEntity::getParentId, rootIds)
                        .eq(ItemCommentEntity::getDeleted, false)
                        .orderByAsc(ItemCommentEntity::getCreatedAt)
                        .orderByAsc(ItemCommentEntity::getId)
        );
        List<ItemCommentEntity> allReplies = replyPage != null && replyPage.getRecords() != null
                ? replyPage.getRecords()
                : List.of();

        Set<Long> userIds = new HashSet<>();
        for (ItemCommentEntity r : roots) {
            userIds.add(r.getUserId());
        }
        Map<Long, List<ItemCommentEntity>> repliesByRoot = new HashMap<>();
        for (ItemCommentEntity rep : allReplies) {
            userIds.add(rep.getUserId());
            if (rep.getReplyToUserId() != null) {
                userIds.add(rep.getReplyToUserId());
            }
            repliesByRoot.computeIfAbsent(rep.getParentId(), k -> new ArrayList<>()).add(rep);
        }

        Map<Long, String> nicknameMap = loadNicknames(userIds);
        List<ItemCommentData> records = roots.stream().map(root -> {
            List<ItemCommentData> childDtos = repliesByRoot.getOrDefault(root.getId(), List.of()).stream()
                    .map(rep -> toDto(rep, item.getSellerId(), nicknameMap, List.of()))
                    .toList();
            return toDto(root, item.getSellerId(), nicknameMap, childDtos);
        }).toList();

        return new PageResult<>(records, rootPage.getTotal(), safePage, safeSize);
    }

    @Transactional
    public ItemCommentData createComment(Long userId, Long itemId, Long parentId, String rawContent) {
        String content = rawContent != null ? rawContent.trim() : "";
        if (content.isEmpty() || content.length() > 500) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "留言内容长度须在 1 至 500 字之间");
        }
        if (sensitiveWordFilter.containsSensitiveWord(content)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "留言内容包含违规敏感词，请修改后发布");
        }

        ItemEntity item = itemMapper.selectById(itemId);
        if (item == null || item.getStatus() == ItemStatus.REMOVED) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        if (item.getStatus() != ItemStatus.ON_SALE && item.getStatus() != ItemStatus.LOCKED) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前商品状态不可留言");
        }

        Long effectiveParentId = null;
        Long replyToUserId = null;
        if (parentId != null) {
            ItemCommentEntity parent = commentMapper.selectById(parentId);
            if (parent == null || Boolean.TRUE.equals(parent.getDeleted()) || !itemId.equals(parent.getItemId())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "回复的目标留言不存在");
            }
            if (parent.getParentId() != null) {
                ItemCommentEntity root = commentMapper.selectById(parent.getParentId());
                if (root == null || Boolean.TRUE.equals(root.getDeleted()) || !itemId.equals(root.getItemId())) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "主留言不存在或已删除");
                }
                effectiveParentId = root.getId();
            } else {
                effectiveParentId = parent.getId();
            }
            replyToUserId = parent.getUserId();
        }

        LocalDateTime now = LocalDateTime.now(OrderService.APP_ZONE);
        ItemCommentEntity entity = new ItemCommentEntity();
        entity.setItemId(itemId);
        entity.setUserId(userId);
        entity.setParentId(effectiveParentId);
        entity.setReplyToUserId(replyToUserId);
        entity.setContent(content);
        entity.setDeleted(false);
        entity.setCreatedAt(now);
        commentMapper.insert(entity);

        String preview = TextTruncator.truncateWithEllipsis(content, 60);
        if (replyToUserId != null && !replyToUserId.equals(userId)) {
            notificationService.notifyUser(
                    replyToUserId,
                    NotificationType.ITEM_COMMENT,
                    "您的商品留言收到了新回复",
                    "「" + item.getTitle() + "」：" + preview,
                    "ITEM",
                    itemId
            );
        }
        if (!userId.equals(item.getSellerId()) && (replyToUserId == null || !replyToUserId.equals(item.getSellerId()))) {
            notificationService.notifyUser(
                    item.getSellerId(),
                    NotificationType.ITEM_COMMENT,
                    "您的商品收到了新留言",
                    "「" + item.getTitle() + "」：" + preview,
                    "ITEM",
                    itemId
            );
        }

        Set<Long> uids = new HashSet<>();
        uids.add(userId);
        if (replyToUserId != null) {
            uids.add(replyToUserId);
        }
        Map<Long, String> nicknameMap = loadNicknames(uids);
        return toDto(entity, item.getSellerId(), nicknameMap, List.of());
    }

    @Transactional
    public void deleteComment(Long actorId, boolean isAdmin, Long commentId) {
        ItemCommentEntity comment = commentMapper.selectById(commentId);
        if (comment == null || Boolean.TRUE.equals(comment.getDeleted())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "留言不存在");
        }
        if (!isAdmin && !actorId.equals(comment.getUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅留言作者或管理员可删除");
        }
        commentMapper.softDelete(commentId);
        if (comment.getParentId() == null) {
            commentMapper.softDeleteRepliesByParentId(commentId);
        }
    }

    private ItemCommentData toDto(
            ItemCommentEntity e,
            Long sellerId,
            Map<Long, String> nicknameMap,
            List<ItemCommentData> replies
    ) {
        return new ItemCommentData(
                e.getId(),
                e.getItemId(),
                e.getUserId(),
                nicknameMap.getOrDefault(e.getUserId(), "校内同学"),
                sellerId != null && sellerId.equals(e.getUserId()),
                e.getParentId(),
                e.getReplyToUserId(),
                e.getReplyToUserId() != null ? nicknameMap.getOrDefault(e.getReplyToUserId(), "校内同学") : null,
                e.getContent(),
                e.getCreatedAt(),
                replies
        );
    }

    private Map<Long, String> loadNicknames(Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<UserEntity> users = userMapper.selectByIds(userIds);
        if (users == null || users.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, String> map = new HashMap<>(users.size());
        for (UserEntity u : users) {
            map.put(u.getId(), u.getNickname());
        }
        return map;
    }
}
