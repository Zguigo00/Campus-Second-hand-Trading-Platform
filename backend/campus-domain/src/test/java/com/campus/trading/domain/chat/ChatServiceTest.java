package com.campus.trading.domain.chat;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.domain.item.ItemEntity;
import com.campus.trading.domain.item.ItemImageMapper;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.realtime.RealtimeMessageGateway;
import com.campus.trading.domain.storage.StorageService;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock
    private ChatSessionMapper sessionMapper;
    @Mock
    private ChatMessageMapper messageMapper;
    @Mock
    private ItemMapper itemMapper;
    @Mock
    private ItemImageMapper itemImageMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private StorageService storageService;
    @Mock
    private RealtimeMessageGateway realtimeMessageGateway;

    private ChatService chatService;

    @BeforeEach
    void setUp() {
        lenient().when(itemImageMapper.selectList(any())).thenReturn(List.of());
        lenient().when(userMapper.selectById(10L)).thenReturn(user(10L, "卖家", 100));
        lenient().when(userMapper.selectById(20L)).thenReturn(user(20L, "买家", 100));
        lenient().when(userMapper.selectByIds(any())).thenReturn(List.of(user(10L, "卖家", 100), user(20L, "买家", 100)));
        chatService = new ChatService(
                sessionMapper,
                messageMapper,
                itemMapper,
                itemImageMapper,
                userMapper,
                storageService,
                new DfaSensitiveWordFilter(),
                realtimeMessageGateway
        );
    }

    @Test
    void openSessionRejectsSelfChatAndCreatesNewSessionForBuyer() {
        ItemEntity item = item(100L, 10L);
        when(itemMapper.selectById(100L)).thenReturn(item);

        assertThatThrownBy(() -> chatService.openOrGetSession(10L, 100L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);

        when(sessionMapper.selectOne(any())).thenReturn(null);
        doAnswer(inv -> {
            ChatSessionEntity e = inv.getArgument(0);
            e.setId(77L);
            return 1;
        }).when(sessionMapper).insert(any(ChatSessionEntity.class));

        ChatSessionData session = chatService.openOrGetSession(20L, 100L);
        assertThat(session.id()).isEqualTo(77L);
        assertThat(session.itemId()).isEqualTo(100L);
        assertThat(session.counterpartyId()).isEqualTo(10L);
    }

    @Test
    void sendMessagePersistsUpdatesSessionAndPushesRealtimeToReceiverOnlyWhenAuthorized() {
        ChatSessionEntity session = new ChatSessionEntity();
        session.setId(77L);
        session.setItemId(100L);
        session.setBuyerId(20L);
        session.setSellerId(10L);
        when(sessionMapper.selectById(77L)).thenReturn(session);

        // Unrelated user forbidden
        assertThatThrownBy(() -> chatService.sendMessage(999L, 77L, "打扰一下"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        doAnswer(inv -> {
            ChatMessageEntity m = inv.getArgument(0);
            m.setId(801L);
            return 1;
        }).when(messageMapper).insert(any(ChatMessageEntity.class));

        ChatMessageData sent = chatService.sendMessage(20L, 77L, "你好，今天下午方便在图书馆面交吗？");
        assertThat(sent.id()).isEqualTo(801L);
        assertThat(sent.senderId()).isEqualTo(20L);
        assertThat(sent.receiverId()).isEqualTo(10L);

        verify(sessionMapper).touchLastMessageAt(eq(77L), any());
        verify(realtimeMessageGateway).pushChatMessage(eq(10L), eq(sent));
        verify(realtimeMessageGateway).pushChatMessage(eq(20L), eq(sent));
        verify(realtimeMessageGateway, never()).pushChatMessage(eq(999L), any());
    }

    @Test
    void openSessionRecoversFromConcurrentDuplicateKeyWithoutNpe() {
        ItemEntity item = item(100L, 10L);
        when(itemMapper.selectById(100L)).thenReturn(item);

        ChatSessionEntity existing = new ChatSessionEntity();
        existing.setId(88L);
        existing.setItemId(100L);
        existing.setBuyerId(20L);
        existing.setSellerId(10L);

        when(sessionMapper.selectOne(any())).thenReturn(null, existing);
        when(sessionMapper.insert(any(ChatSessionEntity.class)))
                .thenThrow(new DuplicateKeyException("uk_chat_item_buyer_seller"));

        ChatSessionData result = chatService.openOrGetSession(20L, 100L);
        assertThat(result.id()).isEqualTo(88L);
        assertThat(result.counterpartyId()).isEqualTo(10L);
    }

    @Test
    void listSessionsBatchesLatestMessagesWithoutNPlusOneQueries() {
        ChatSessionEntity s1 = new ChatSessionEntity();
        s1.setId(1L);
        s1.setItemId(100L);
        s1.setBuyerId(20L);
        s1.setSellerId(10L);

        Page<ChatSessionEntity> page = new Page<>(1, 100, 1);
        page.setRecords(List.of(s1));
        when(sessionMapper.selectPage(any(), any())).thenReturn(page);
        when(itemMapper.selectByIds(any())).thenReturn(List.of(item(100L, 10L)));
        when(messageMapper.countUnreadGroupedBySession(20L)).thenReturn(List.of());

        ChatMessageEntity latest = new ChatMessageEntity();
        latest.setId(99L);
        latest.setSessionId(1L);
        latest.setContent("最新消息预览");
        when(messageMapper.findLatestBySessionIds(any())).thenReturn(List.of(latest));

        List<ChatSessionData> list = chatService.listSessions(20L);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).lastMessagePreview()).isEqualTo("最新消息预览");
        verify(messageMapper, never()).findLatestBySession(any());
    }

    private ItemEntity item(Long id, Long sellerId) {
        ItemEntity e = new ItemEntity();
        e.setId(id);
        e.setSellerId(sellerId);
        e.setTitle("机械键盘");
        e.setPrice(new BigDecimal("199.00"));
        e.setStatus(ItemStatus.ON_SALE);
        return e;
    }

    private UserEntity user(Long id, String nickname, int credit) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setNickname(nickname);
        u.setCreditScore(credit);
        return u;
    }
}
