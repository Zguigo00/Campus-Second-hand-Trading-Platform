package com.campus.trading.domain.chat;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

public interface ChatSessionMapper extends BaseMapper<ChatSessionEntity> {

    @Update("UPDATE chat_sessions SET last_message_at = #{at} WHERE id = #{sessionId}")
    int touchLastMessageAt(@Param("sessionId") Long sessionId, @Param("at") LocalDateTime at);
}
