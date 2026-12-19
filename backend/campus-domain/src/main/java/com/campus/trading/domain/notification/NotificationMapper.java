package com.campus.trading.domain.notification;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface NotificationMapper extends BaseMapper<NotificationEntity> {

    @Select("SELECT COUNT(*) FROM sys_notifications WHERE user_id = #{userId} AND read_flag = 0")
    long countUnread(@Param("userId") Long userId);

    @Update("UPDATE sys_notifications SET read_flag = 1 WHERE id = #{id} AND user_id = #{userId} AND read_flag = 0")
    int markRead(@Param("id") Long id, @Param("userId") Long userId);

    @Update("UPDATE sys_notifications SET read_flag = 1 WHERE user_id = #{userId} AND read_flag = 0")
    int markAllRead(@Param("userId") Long userId);
}
