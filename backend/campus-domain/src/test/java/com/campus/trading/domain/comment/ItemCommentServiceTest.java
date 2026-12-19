package com.campus.trading.domain.comment;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.domain.item.ItemEntity;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.notification.NotificationService;
import com.campus.trading.domain.notification.NotificationType;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemCommentServiceTest {

    @Mock
    private ItemCommentMapper commentMapper;
    @Mock
    private ItemMapper itemMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private NotificationService notificationService;

    private ItemCommentService commentService;

    @BeforeEach
    void setUp() {
        lenient().when(userMapper.selectByIds(any())).thenReturn(List.of(user(10L, "卖家"), user(20L, "买家A"), user(30L, "买家B")));
        lenient().when(userMapper.selectById(10L)).thenReturn(user(10L, "卖家"));
        lenient().when(userMapper.selectById(20L)).thenReturn(user(20L, "买家A"));
        lenient().when(userMapper.selectById(30L)).thenReturn(user(30L, "买家B"));
        commentService = new ItemCommentService(
                commentMapper,
                itemMapper,
                userMapper,
                new DfaSensitiveWordFilter(),
                notificationService
        );
    }

    @Test
    void createRootCommentFiltersSensitiveWordsAndNotifiesSeller() {
        ItemEntity item = item(100L, 10L, ItemStatus.ON_SALE);
        when(itemMapper.selectById(100L)).thenReturn(item);
        doAnswer(inv -> {
            ItemCommentEntity e = inv.getArgument(0);
            e.setId(1L);
            return 1;
        }).when(commentMapper).insert(any(ItemCommentEntity.class));

        ItemCommentData created = commentService.createComment(20L, 100L, null, "请问九成新有划痕吗？");
        assertThat(created.id()).isEqualTo(1L);
        assertThat(created.parentId()).isNull();
        assertThat(created.isSeller()).isFalse();

        verify(notificationService).notifyUser(
                eq(10L), eq(NotificationType.ITEM_COMMENT), anyString(), anyString(), eq("ITEM"), eq(100L)
        );
    }

    @Test
    void replyingToNestedReplyFlattensToTwoLevelsAndNotifiesReplyTarget() {
        ItemEntity item = item(100L, 10L, ItemStatus.ON_SALE);
        when(itemMapper.selectById(100L)).thenReturn(item);

        ItemCommentEntity root = new ItemCommentEntity();
        root.setId(1L);
        root.setItemId(100L);
        root.setUserId(30L);
        root.setParentId(null);
        root.setDeleted(false);
        when(commentMapper.selectById(1L)).thenReturn(root);

        ItemCommentEntity level2Reply = new ItemCommentEntity();
        level2Reply.setId(5L);
        level2Reply.setItemId(100L);
        level2Reply.setUserId(20L);
        level2Reply.setParentId(1L);
        level2Reply.setDeleted(false);
        when(commentMapper.selectById(5L)).thenReturn(level2Reply);

        doAnswer(inv -> {
            ItemCommentEntity e = inv.getArgument(0);
            e.setId(6L);
            return 1;
        }).when(commentMapper).insert(any(ItemCommentEntity.class));

        ItemCommentData created = commentService.createComment(10L, 100L, 5L, "没有划痕，几乎全新");

        ArgumentCaptor<ItemCommentEntity> cap = ArgumentCaptor.forClass(ItemCommentEntity.class);
        verify(commentMapper).insert(cap.capture());
        assertThat(cap.getValue().getParentId()).isEqualTo(1L);
        assertThat(cap.getValue().getReplyToUserId()).isEqualTo(20L);
        assertThat(created.isSeller()).isTrue();

        verify(notificationService).notifyUser(
                eq(20L), eq(NotificationType.ITEM_COMMENT), anyString(), anyString(), eq("ITEM"), eq(100L)
        );
    }

    @Test
    void deleteCommentEnforcesAuthorOrAdminPermission() {
        ItemCommentEntity comment = new ItemCommentEntity();
        comment.setId(8L);
        comment.setUserId(20L);
        comment.setDeleted(false);
        when(commentMapper.selectById(8L)).thenReturn(comment);
        when(commentMapper.softDelete(8L)).thenReturn(1);

        assertThatThrownBy(() -> commentService.deleteComment(30L, false, 8L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        commentService.deleteComment(20L, false, 8L);
        verify(commentMapper).softDelete(8L);
        verify(commentMapper).softDeleteRepliesByParentId(8L);
    }

    @Test
    void replyingToOrphanedReplyWhoseRootWasDeletedThrowsNotFound() {
        ItemEntity item = item(100L, 10L, ItemStatus.ON_SALE);
        when(itemMapper.selectById(100L)).thenReturn(item);

        ItemCommentEntity deletedRoot = new ItemCommentEntity();
        deletedRoot.setId(1L);
        deletedRoot.setItemId(100L);
        deletedRoot.setDeleted(true);
        when(commentMapper.selectById(1L)).thenReturn(deletedRoot);

        ItemCommentEntity orphanReply = new ItemCommentEntity();
        orphanReply.setId(5L);
        orphanReply.setItemId(100L);
        orphanReply.setUserId(20L);
        orphanReply.setParentId(1L);
        orphanReply.setDeleted(false);
        when(commentMapper.selectById(5L)).thenReturn(orphanReply);

        assertThatThrownBy(() -> commentService.createComment(30L, 100L, 5L, "追问一句"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    private ItemEntity item(Long id, Long sellerId, ItemStatus status) {
        ItemEntity e = new ItemEntity();
        e.setId(id);
        e.setSellerId(sellerId);
        e.setTitle("无线鼠标");
        e.setStatus(status);
        return e;
    }

    private UserEntity user(Long id, String nickname) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setNickname(nickname);
        return u;
    }
}
