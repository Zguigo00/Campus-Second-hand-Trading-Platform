package com.campus.trading.domain.user;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface UserMapper extends BaseMapper<UserEntity> {

    @Update("UPDATE users SET credit_score = LEAST(150, GREATEST(0, credit_score + #{delta})) WHERE id = #{userId}")
    int adjustCreditScore(@Param("userId") Long userId, @Param("delta") int delta);
}
