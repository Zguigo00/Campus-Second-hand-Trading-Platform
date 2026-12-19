package com.campus.trading.domain.chat;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface ChatMessageMapper extends BaseMapper<ChatMessageEntity> {

    @Update("UPDATE chat_messages SET read_flag = 1 WHERE session_id = #{sessionId} AND receiver_id = #{receiverId} AND read_flag = 0")
    int markSessionMessagesRead(@Param("sessionId") Long sessionId, @Param("receiverId") Long receiverId);

    @Select("SELECT COUNT(*) FROM chat_messages WHERE receiver_id = #{receiverId} AND read_flag = 0")
    long countTotalUnread(@Param("receiverId") Long receiverId);

    @Select("SELECT COUNT(*) FROM chat_messages WHERE session_id = #{sessionId} AND receiver_id = #{receiverId} AND read_flag = 0")
    long countSessionUnread(@Param("sessionId") Long sessionId, @Param("receiverId") Long receiverId);

    @Select("SELECT * FROM chat_messages WHERE session_id = #{sessionId} ORDER BY id DESC LIMIT 1")
    ChatMessageEntity findLatestBySession(@Param("sessionId") Long sessionId);

    @Select("""
            SELECT session_id AS sessionId, COUNT(*) AS unreadCount
            FROM chat_messages
            WHERE receiver_id = #{receiverId} AND read_flag = 0
            GROUP BY session_id
            """)
    List<SessionUnreadRow> countUnreadGroupedBySession(@Param("receiverId") Long receiverId);

    record SessionUnreadRow(Long sessionId, Long unreadCount) {
    }
}
